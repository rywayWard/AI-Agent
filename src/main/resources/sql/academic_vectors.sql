-- ============================================================
-- 学术知识库 PGVector 建表 SQL
-- 表名: academic_vectors
-- 用途: 学术研究员 Agent 的向量存储，支持论文片段的相似度检索
-- 前置条件: PostgreSQL + pgvector 扩展
-- ============================================================

-- 1. 启用 pgvector 扩展（如果未启用）
CREATE EXTENSION IF NOT EXISTS vector;

-- 2. 创建学术向量表
CREATE TABLE IF NOT EXISTS academic_vectors (
    id              UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    content         TEXT NOT NULL,                          -- 文档片段内容
    metadata        JSONB DEFAULT '{}',                    -- 元数据（JSON）
    embedding       vector(1536),                          -- 向量（DashScope text-embedding-v2, 1536维）
    created_at      TIMESTAMP DEFAULT CURRENT_TIMESTAMP,   -- 创建时间
    updated_at      TIMESTAMP DEFAULT CURRENT_TIMESTAMP    -- 更新时间
);

-- 3. 创建 HNSW 向量索引（余弦相似度，提升检索性能）
CREATE INDEX IF NOT EXISTS idx_academic_vectors_embedding
    ON academic_vectors USING hnsw (embedding vector_cosine_ops)
    WITH (m = 16, ef_construction = 64);

-- 4. 创建元数据索引（支持按来源、年份、证据等级过滤）
CREATE INDEX IF NOT EXISTS idx_academic_vectors_source
    ON academic_vectors ((metadata->>'source'));

CREATE INDEX IF NOT EXISTS idx_academic_vectors_year
    ON academic_vectors (((metadata->>'year')::int));

CREATE INDEX IF NOT EXISTS idx_academic_vectors_evidence
    ON academic_vectors ((metadata->>'evidenceLevel'));

CREATE INDEX IF NOT EXISTS idx_academic_vectors_paper_id
    ON academic_vectors ((metadata->>'paperId'));

-- 5. 添加幂等唯一约束（防止重复入库）
-- 注意: PostgreSQL 的 UNIQUE 约束不支持直接在 JSONB 字段上创建
-- 幂等逻辑通过 AcademicKnowledgeBase.deleteByPaperId() 在应用层实现
-- 即入库前先删除同 paperId 的已有记录，再插入新记录

-- ============================================================
-- 元数据字段说明 (metadata JSONB)
-- ============================================================
-- {
--   "paperId":       "arXiv:2301.01234",     -- 论文唯一标识
--   "chunkIndex":    0,                       -- 分块索引（从0开始）
--   "title":         "Attention Is All You Need",  -- 论文标题
--   "authors":       "Vaswani et al.",        -- 作者
--   "year":          2017,                    -- 发表年份
--   "source":        "arxiv",                 -- 来源：arxiv / pubmed / local
--   "evidenceLevel": "B",                     -- 证据等级：A/B/C/D
--   "section":       "Introduction",          -- 所属章节
--   "doi":           "10.1234/xxx",           -- DOI（如果有）
--   "filePath":      "papers/attention.pdf",  -- 原始文件路径
--   "totalChunks":   12                       -- 该论文总分块数
-- }

-- ============================================================
-- 检索查询示例
-- ============================================================
-- 向量相似度搜索（Top-K）
-- SELECT id, content, metadata,
--        1 - (embedding <=> :query_embedding) AS similarity
-- FROM academic_vectors
-- WHERE 1 - (embedding <=> :query_embedding) > :threshold
-- ORDER BY embedding <=> :query_embedding
-- LIMIT :top_k;

-- 按来源过滤
-- SELECT * FROM academic_vectors
-- WHERE metadata->>'source' = 'arxiv'
-- ORDER BY embedding <=> :query_embedding
-- LIMIT 5;

-- 按年份范围过滤
-- SELECT * FROM academic_vectors
-- WHERE (metadata->>'year')::int BETWEEN 2020 AND 2024
-- ORDER BY embedding <=> :query_embedding
-- LIMIT 5;

-- 按 paperId 删除（幂等入库前清理）
-- DELETE FROM academic_vectors WHERE metadata->>'paperId' = 'arXiv:2301.01234';

-- 查看知识库统计
-- SELECT
--   COUNT(*) AS total_chunks,
--   COUNT(DISTINCT metadata->>'paperId') AS unique_papers
-- FROM academic_vectors;
