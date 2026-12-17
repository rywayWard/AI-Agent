# 02 学术知识库混合检索

一个问题可能同时包含精确名称和自然语言描述。关键词检索适合标题、编号和术语，向量检索适合相近表述。两路从同一张学术向量表取候选，按 RRF 融合后返回 Top K。

```mermaid
flowchart LR
    Q[学术问题] --> D[pgvector 语义召回]
    Q --> L[PostgreSQL 全文检索]
    D --> R[RRF 按文档 ID 去重和融合排名]
    L --> R
    R --> A[Top K 文档片段]
```

| 决策 | 实现 |
| --- | --- |
| 词法检索 | 使用 PostgreSQL 的 GIN 表达式索引和 `ts_rank_cd`，索引正文、论文标题和上传文件名 |
| 排名融合 | 对每一路以 `1/(60 + 排名)` 累加，避免直接混合量纲不同的相似度和全文检索分值 |
| 故障降级 | 单路失败时保留另一路可用结果，词法为空时保持向量排序 |
| 会话范围 | 指定会话时，两路均按该 ID 筛选。未指定时，新增词法分支仅检索共享资料，向量分支沿用既有行为 |
| 输出兼容 | 保留 `content`、`metadata` 和旧 `score` 字段，融合结果另提供 `fusionScore` |

Flyway V6 为默认的 `public.academic_vectors` 增加全文及会话索引，历史文档可以直接进入索引。默认表启用混合检索，`app.academic-researcher.hybrid-search-enabled=false` 可恢复单路向量检索。自定义模式或表名继续使用向量分支。

## 面试讲解

> 我在学术 RAG 上补了词法召回，以覆盖只用向量容易漏掉的精确术语。两路分值不能直接相加，所以我用 RRF 按各自名次融合，双路都命中的文档自然更靠前。单路不可用时还能返回另一侧结果。下一步用标注查询量化 Recall@K 和 MRR，分别看语义类与精确词类。

## 验证范围

`mvn -B -ntp "-Dtest=ReciprocalRankFusionTest" test` 覆盖双路交集、重复文档、稳定排序和单路候选。词法使用 PostgreSQL `simple` 配置，中文分词能力有限。当前会话标识依旧来自工具参数，会话归属校验是独立的授权边界。数据库迁移执行、索引计划和实际召回需要有 pgvector 的测试库验证。

参考 [pgvector 混合检索](https://github.com/pgvector/pgvector#hybrid-search) 和 [PostgreSQL 全文查询及排名](https://www.postgresql.org/docs/current/textsearch-controls.html)。
