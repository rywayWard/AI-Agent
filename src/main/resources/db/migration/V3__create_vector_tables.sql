-- ============================================================
-- V3__create_vector_tables.sql — 创建向量存储表
-- love_app_vectors: 恋爱大师知识库
-- academic_vectors: 学术研究员知识库
-- ============================================================

-- 恋爱大师向量表
CREATE TABLE IF NOT EXISTS love_app_vectors (
    id          UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    content     TEXT NOT NULL,
    metadata    JSONB,
    embedding   vector(1536)
);

-- HNSW 索引（余弦相似度）
CREATE INDEX IF NOT EXISTS idx_love_app_vectors_embedding ON love_app_vectors
    USING hnsw (embedding vector_cosine_ops);

-- ============================================================

-- 学术研究员向量表
CREATE TABLE IF NOT EXISTS academic_vectors (
    id          UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    content     TEXT NOT NULL,
    metadata    JSONB,
    embedding   vector(1536)
);

-- HNSW 索引（余弦相似度）
CREATE INDEX IF NOT EXISTS idx_academic_vectors_embedding ON academic_vectors
    USING hnsw (embedding vector_cosine_ops);

-- 元数据索引（按 paperId 查询，用于幂等去重）
CREATE INDEX IF NOT EXISTS idx_academic_vectors_paper_id ON academic_vectors
    ((metadata->>'paperId'));
