package com.ry.ryaiagent.config;

/**
 * CORS 配置已迁移到 SecurityConfig 统一管理
 * （Spring Security 的 cors() 优先级高于 WebMvcConfigurer，
 *   两处同时配置会导致冲突，因此此类不再注册 CORS 规则）
 *
 * 允许的域名在 application.yml 中配置：
 *   app.auth.cors.allowed-origins=http://localhost:5173,http://localhost:3000
 * 生产环境通过环境变量 CORS_ALLOWED_ORIGINS 注入实际域名
 */
