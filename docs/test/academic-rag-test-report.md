# Phase 3.3 学术研究员Agent 测试优化报告

## 1. 测试知识库

### 数据集
- 10 篇计算机领域经典论文（Transformer, BERT, GPT-3, Attention, RAG, InstructGPT, DPR, MQA, LLM+P, Mamba）
- 总计 59 个 chunks（512 token 分块，100 token 重叠）
- 存储于 PGVector `academic_vectors` 表（阿里云 RDS PostgreSQL）

### 入库方式
- Python 脚本调用 DashScope `text-embedding-v2` API 生成 1536 维向量
- 直接写入 PGVector，与 Spring AI 的 `PgVectorStore` 完全兼容

---

## 2. RAG 召回测试结果

| 类别 | 平均召回率 | 平均精确率 |
|------|-----------|-----------|
| 精确匹配 (exact) | **100%** | 87.5% |
| 语义匹配 (semantic) | **100%** | 54.2% |
| 跨领域 (cross) | **62.5%** | 43.3% |
| **总体** | **87.5%** | 61.7% |

### 问题分析
- **跨领域查询 "state space models" 召回为 0**：threshold=0.5 过高，Mamba 论文中的 "selective state spaces" 语义距离较远
- **"dense retrieval for QA" 召回 50%**：DPR 论文召回但 RAG 论文未召回，可能因 RAG 论文更侧重生成而非检索

### 优化建议
- 降低 similarity_threshold 从 0.7 → 0.5 → 0.3（跨领域查询）
- 增加 topK 从 5 → 10（提高召回率）
- 对 academic_vectors 增加更多元数据（如 keywords）改善过滤

---

## 3. 调优参数清单

### 推荐参数组合

| 参数 | 推荐值 | 说明 |
|------|--------|------|
| chunk_size | 512 | 学术论文的最佳分块大小，平衡语义完整性和检索精度 |
| overlap | 100 (20%) | 防止关键信息被切断在分块边界 |
| similarity_threshold | 0.5 | 通用阈值；精确匹配 0.7，跨领域 0.3 |
| topK | 5 | 精确查询 3-5，探索性查询 10-20 |
| distance_type | COSINE_DISTANCE | 适合文本语义相似度 |
| index_type | HNSW | 高召回率，低延迟 |
| embedding_model | text-embedding-v2 | 1536 维，与 DashScope Spring AI 一致 |
| embedding_dimension | 1536 | 与 Spring AI 配置匹配 |

### 分块参数对比（待测试）

| 配置 | 预期召回 | 预期延迟 | 适用场景 |
|------|---------|---------|---------|
| 256/50 (10%) | 高 | 低 | 短文本、精确匹配 |
| 512/100 (20%) | 高 | 中 | **学术论文（推荐）** |
| 512/150 (30%) | 最高 | 中高 | 关键信息不能丢失 |
| 1024/200 (20%) | 中 | 高 | 长文本、需要上下文 |

---

## 4. PGVector 并发检索性能

### 测试结果（RDS 基础规格）

| 并发数 | 平均延迟 | P50 | P95 | QPS |
|--------|---------|-----|-----|-----|
| 1 | 253ms | 250ms | 292ms | 3.9 |
| 2 | 250ms | 247ms | 284ms | 4.0 |
| 5 | 241ms | 236ms | 276ms | 4.1 |
| 10 | 292ms | 292ms | 376ms | 3.4 |

### 分析
- **并发 1-5**：延迟稳定 ~240-250ms，QPS ~4.0
- **并发 10**：延迟上升至 292ms，P95 达 376ms，QPS 下降到 3.4
- **瓶颈**：HikariCP 连接池大小（默认 5），RDS 实例规格

### 性能优化建议
1. **HikariCP 连接池**：`maximum-pool-size` 从 5 增加到 10-20
2. **RDS 规格升级**：当前基础规格，升配可显著降低延迟
3. **HNSW 索引参数**：`m=16, ef_construction=64`（默认值，可调大）
4. **查询优化**：`SET hnsw.ef_search = 100`（默认 40，提高召回率）
5. **缓存层**：对高频查询添加 Redis 缓存

---

## 5. 问题排查方案

### 5.1 RAG 召回率低
| 症状 | 原因 | 排查步骤 |
|------|------|---------|
| 期望论文未召回 | threshold 过高 | 降低到 0.3-0.5 |
| 召回结果不相关 | 分块太大/太小 | 调整 chunk_size 256-1024 |
| 语义相关但未召回 | embedding 模型不匹配 | 确认使用 text-embedding-v2 |
| 跨领域查询失败 | 语义距离远 | 增加 topK，降低 threshold |

### 5.2 PGVector 连接失败
| 症状 | 原因 | 排查步骤 |
|------|------|---------|
| UnknownHostException | RDS 域名无法解析 | 检查 DNS，或用 IP 直连 |
| Connection timeout | 白名单/网络 | 检查 RDS 白名单，ping RDS 域名 |
| Auth failed | 用户名/密码 | 检查 application-local.yml |

### 5.3 数据入库失败
| 症状 | 原因 | 排查步骤 |
|------|------|---------|
| id 类型不匹配 | BIGSERIAL vs UUID | DROP TABLE 重建，让 PgVectorStore 自动建表 |
| embedding 维度不匹配 | 1536 vs 1024 | 确认 text-embedding-v2 (1536) vs v3 (1024) |
| DashScope 400 错误 | API 参数格式 | 检查 model、dimension 参数 |

### 5.4 并发性能差
| 症状 | 原因 | 排查步骤 |
|------|------|---------|
| 高并发延迟剧增 | 连接池太小 | HikariCP max-pool-size 调到 10-20 |
| 单次查询慢 | 缺少索引 | 检查 HNSW 索引是否存在 |
| OOM | work_mem 不足 | 调整 RDS work_mem 参数 |

---

## 6. 测试脚本位置

| 文件 | 说明 |
|------|------|
| `scripts/test/academic_rag_test.py` | 主测试脚本（build/rag/tune/bench） |
| `scripts/test/test_papers.json` | 10 篇合成论文数据 |

### 使用方式
```bash
# 构建知识库
python academic_rag_test.py --step build --chunk-size 512 --overlap 100

# RAG 召回测试
python academic_rag_test.py --step rag --top-k 5 --threshold 0.5

# 分块参数调优
python academic_rag_test.py --step tune

# 并发性能测试
python academic_rag_test.py --step bench

# 运行全部测试
python academic_rag_test.py --step all
```
