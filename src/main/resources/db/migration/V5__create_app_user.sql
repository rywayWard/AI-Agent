-- ============================================================
-- V5__create_app_user.sql — 用户表（支持多用户注册和角色管理）
-- ============================================================

CREATE TABLE IF NOT EXISTS app_user (
    id            UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    username      VARCHAR(50) NOT NULL UNIQUE,
    password_hash VARCHAR(72) NOT NULL,
    role          VARCHAR(20) NOT NULL DEFAULT 'USER',
    created_at    TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_app_user_username ON app_user(username);
CREATE INDEX IF NOT EXISTS idx_app_user_role ON app_user(role);

COMMENT ON TABLE app_user IS '系统用户表';
COMMENT ON COLUMN app_user.id IS '用户ID (UUID)';
COMMENT ON COLUMN app_user.username IS '用户名（唯一）';
COMMENT ON COLUMN app_user.password_hash IS 'BCrypt加密密码';
COMMENT ON COLUMN app_user.role IS '角色：ADMIN / USER';
COMMENT ON COLUMN app_user.created_at IS '创建时间';
COMMENT ON COLUMN app_user.updated_at IS '更新时间';
