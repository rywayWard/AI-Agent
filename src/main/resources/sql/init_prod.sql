-- ============================================================
-- ry-ai-agent 生产数据库初始化脚本
-- 目标: 阿里云 RDS PostgreSQL 16 (新实例 pgm-2ze2aoz075ad3e42)
-- 用途: 建表 + 扩展 + 索引，应用启动前执行
-- ============================================================

-- 1. 启用 pgvector 扩展（向量检索核心依赖）
CREATE EXTENSION IF NOT EXISTS vector;

-- ============================================================
-- 2. 会话表 agent_session
-- ============================================================
CREATE TABLE IF NOT EXISTS agent_session (
    session_id    VARCHAR(36)  PRIMARY KEY,                -- UUID 字符串
    agent_type    VARCHAR(30)  NOT NULL,                   -- love_app / code_craftsman / academic_researcher / yu_manus
    title         VARCHAR(100) NOT NULL DEFAULT '新对话',   -- 会话标题
    user_id       VARCHAR(50)  NOT NULL DEFAULT 'default',  -- 用户隔离（v7 安全加固）
    is_deleted    BOOLEAN      NOT NULL DEFAULT false,      -- 逻辑删除
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_agent_session_agent_type ON agent_session(agent_type);
CREATE INDEX IF NOT EXISTS idx_agent_session_user_id ON agent_session(user_id);
CREATE INDEX IF NOT EXISTS idx_agent_session_updated_at ON agent_session(updated_at);
CREATE INDEX IF NOT EXISTS idx_agent_session_is_deleted ON agent_session(is_deleted);

COMMENT ON TABLE agent_session IS 'Agent 会话表';
COMMENT ON COLUMN agent_session.session_id IS '会话 ID (UUID)';
COMMENT ON COLUMN agent_session.agent_type IS 'Agent 类型';
COMMENT ON COLUMN agent_session.title IS '会话标题';
COMMENT ON COLUMN agent_session.user_id IS '用户 ID（数据隔离）';
COMMENT ON COLUMN agent_session.is_deleted IS '逻辑删除标记';

-- ============================================================
-- 3. 消息表 session_message
-- ============================================================
CREATE TABLE IF NOT EXISTS session_message (
    id            BIGSERIAL    PRIMARY KEY,
    session_id    VARCHAR(36)  NOT NULL,                   -- 关联 agent_session
    agent_type    VARCHAR(30)  NOT NULL DEFAULT 'love_app', -- 消息来源 Agent
    role          VARCHAR(20)  NOT NULL,                   -- user / assistant / system / tool
    content       TEXT         NOT NULL DEFAULT '',         -- 消息内容
    event_type    VARCHAR(30)  NOT NULL DEFAULT 'answer',  -- thinking / tool_call / tool_result / answer / chat_memory
    step_number   INTEGER      NOT NULL DEFAULT 0,         -- 步骤序号（Agent 思考链）
    is_deleted    BOOLEAN      NOT NULL DEFAULT false,      -- 逻辑删除
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_session_message_session_id ON session_message(session_id);
CREATE INDEX IF NOT EXISTS idx_session_message_role ON session_message(role);
CREATE INDEX IF NOT EXISTS idx_session_message_event_type ON session_message(event_type);
CREATE INDEX IF NOT EXISTS idx_session_message_is_deleted ON session_message(is_deleted);
CREATE INDEX IF NOT EXISTS idx_session_message_created_at ON session_message(created_at);

COMMENT ON TABLE session_message IS '会话消息表';
COMMENT ON COLUMN session_message.session_id IS '关联会话 ID';
COMMENT ON COLUMN session_message.agent_type IS '消息来源 Agent';
COMMENT ON COLUMN session_message.role IS '消息角色';
COMMENT ON COLUMN session_message.content IS '消息内容';
COMMENT ON COLUMN session_message.event_type IS '事件类型（thinking/tool_call/tool_result/answer/chat_memory）';
COMMENT ON COLUMN session_message.step_number IS '思考链步骤序号';
COMMENT ON COLUMN session_message.is_deleted IS '逻辑删除标记';

-- ============================================================
-- 4. 学术向量表 academic_vectors
-- ============================================================
CREATE TABLE IF NOT EXISTS academic_vectors (
    id              UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    content         TEXT NOT NULL,
    metadata        JSONB DEFAULT '{}',
    embedding       vector(1536),                          -- DashScope text-embedding-v2
    created_at      TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- HNSW 向量索引
CREATE INDEX IF NOT EXISTS idx_academic_vectors_embedding
    ON academic_vectors USING hnsw (embedding vector_cosine_ops)
    WITH (m = 16, ef_construction = 64);

-- 元数据索引
CREATE INDEX IF NOT EXISTS idx_academic_vectors_source
    ON academic_vectors ((metadata->>'source'));

CREATE INDEX IF NOT EXISTS idx_academic_vectors_year
    ON academic_vectors (((metadata->>'year')::int));

CREATE INDEX IF NOT EXISTS idx_academic_vectors_evidence
    ON academic_vectors ((metadata->>'evidenceLevel'));

CREATE INDEX IF NOT EXISTS idx_academic_vectors_paper_id
    ON academic_vectors ((metadata->>'paperId'));

COMMENT ON TABLE academic_vectors IS '学术知识库向量表';

-- ============================================================
-- 5. 恋爱大师向量表 love_app_vectors
--    Spring AI PgVectorStore (initializeSchema=true) 会自动创建
--    但手动预建可确保索引和结构一致
-- ============================================================
CREATE TABLE IF NOT EXISTS love_app_vectors (
    id              UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    content         TEXT NOT NULL,
    metadata        JSONB DEFAULT '{}',
    embedding       vector(1536),                          -- DashScope text-embedding-v2
    created_at      TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_love_app_vectors_embedding
    ON love_app_vectors USING hnsw (embedding vector_cosine_ops)
    WITH (m = 16, ef_construction = 64);

COMMENT ON TABLE love_app_vectors IS '恋爱大师向量表';

-- ============================================================
-- 6. 用户表 app_user
-- ============================================================
CREATE TABLE IF NOT EXISTS app_user (
    id              UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    username        VARCHAR(50) NOT NULL UNIQUE,
    password_hash   VARCHAR(72) NOT NULL,                  -- BCrypt hash
    role            VARCHAR(20) NOT NULL DEFAULT 'USER',   -- ADMIN / USER
    created_at      TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_app_user_username ON app_user(username);
CREATE INDEX IF NOT EXISTS idx_app_user_role ON app_user(role);

COMMENT ON TABLE app_user IS '系统用户表';

-- ============================================================
-- 7. 默认管理员账号
--    不需要手动插入！应用启动时 UserService.initAdminUser() 会自动创建
--    读取环境变量 ADMIN_USERNAME / ADMIN_PASSWORD 做 BCrypt 加密入库
-- ============================================================

-- ============================================================
-- 初始化完成
-- ============================================================
