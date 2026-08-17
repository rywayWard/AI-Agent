-- ============================================================
-- V2__add_pgvector_extension.sql — 启用 PGVector 扩展
-- 在 RDS PostgreSQL 上执行前需确认 pgvector 已安装
-- ============================================================

-- 启用 pgvector 扩展（如果尚未启用）
CREATE EXTENSION IF NOT EXISTS vector;

-- 启用 pgcrypto 扩展（gen_random_uuid 依赖）
CREATE EXTENSION IF NOT EXISTS pgcrypto;
