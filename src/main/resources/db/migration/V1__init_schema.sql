-- ============================================================
-- V1__init_schema.sql — Flyway 初始化迁移脚本
-- 创建 agent_session 表（多 Agent 会话管理）
-- 创建 session_message 表（会话消息记录）
-- ============================================================

-- 1. Agent 会话表
CREATE TABLE IF NOT EXISTS agent_session (
    id              UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    session_id      VARCHAR(64) NOT NULL,           -- 前端生成的会话 ID
    agent_type      VARCHAR(32) NOT NULL,            -- Agent 类型: code_craftsman / academic_researcher / love_app / yu_manus
    title           VARCHAR(256),                    -- 会话标题（自动取首条消息摘要）
    created_at      TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    is_deleted      BOOLEAN DEFAULT FALSE,           -- 软删除标记
    CONSTRAINT uk_session_agent UNIQUE (session_id, agent_type)
);

COMMENT ON TABLE agent_session IS 'Agent 会话管理表';
COMMENT ON COLUMN agent_session.session_id IS '前端生成的会话 ID';
COMMENT ON COLUMN agent_session.agent_type IS 'Agent 类型: code_craftsman / academic_researcher / love_app / yu_manus';
COMMENT ON COLUMN agent_session.title IS '会话标题';
COMMENT ON COLUMN agent_session.is_deleted IS '软删除标记';

-- 索引：按 agent_type + 时间查询
CREATE INDEX IF NOT EXISTS idx_agent_session_type_time ON agent_session (agent_type, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_agent_session_session_id ON agent_session (session_id);

-- 2. 会话消息表
CREATE TABLE IF NOT EXISTS session_message (
    id              UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    session_id      VARCHAR(64) NOT NULL,            -- 关联 agent_session.session_id
    agent_type      VARCHAR(32) NOT NULL,            -- 冗余字段，方便按 Agent 类型过滤
    role            VARCHAR(16) NOT NULL,             -- user / assistant / system / tool
    content         TEXT,                             -- 消息内容
    tool_name       VARCHAR(64),                      -- 工具名称（仅 role=tool 时有值）
    tool_args       TEXT,                             -- 工具参数 JSON（仅 role=tool 时有值）
    tool_result     TEXT,                             -- 工具返回结果（仅 role=tool 时有值）
    step_number     INTEGER DEFAULT 0,                -- ReAct 步骤编号
    event_type      VARCHAR(32),                      -- SSE 事件类型: thinking / tool_call / tool_result / answer / step / done / error
    token_count     INTEGER DEFAULT 0,                -- 消息 token 数
    created_at      TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    is_deleted      BOOLEAN DEFAULT FALSE
);

COMMENT ON TABLE session_message IS '会话消息记录表';
COMMENT ON COLUMN session_message.agent_type IS 'Agent 类型，冗余字段便于按类型过滤';
COMMENT ON COLUMN session_message.role IS '消息角色: user / assistant / system / tool';
COMMENT ON COLUMN session_message.tool_name IS '工具名称（仅 role=tool 时有值）';
COMMENT ON COLUMN session_message.event_type IS 'SSE 事件类型';

-- 索引：按 session_id + 时间查询
CREATE INDEX IF NOT EXISTS idx_session_message_session_time ON session_message (session_id, created_at ASC);
CREATE INDEX IF NOT EXISTS idx_session_message_agent_type ON session_message (agent_type);
