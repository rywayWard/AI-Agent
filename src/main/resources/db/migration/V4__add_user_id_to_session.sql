-- ============================================================
-- V4__add_user_id_to_session.sql — 多用户隔离：agent_session 增加 user_id 字段
-- 历史数据 user_id 为 NULL，应用层自动 fallback 为 "default"
-- ============================================================

-- 新增 user_id 字段（允许 NULL，兼容历史数据）
ALTER TABLE agent_session ADD COLUMN IF NOT EXISTS user_id VARCHAR(64);

COMMENT ON COLUMN agent_session.user_id IS '用户ID，NULL 时应用层 fallback 为 default';

-- 索引：按 user_id 查询用户会话
CREATE INDEX IF NOT EXISTS idx_agent_session_user_id ON agent_session (user_id);

-- 历史数据回填：将已有会话归到 default 用户
UPDATE agent_session SET user_id = 'default' WHERE user_id IS NULL;
