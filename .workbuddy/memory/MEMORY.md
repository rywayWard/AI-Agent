# Project Memory - ry-ai-agent

## Project Overview
- Multi-agent AI system: Spring Boot 3.4.4 + Spring AI 1.0.0 + DashScope (qwen-plus)
- 4 Agents: YuManus(通用) + AcademicResearcher(学术) + CodeCraftsman(代码) + LoveApp(恋爱)
- Database: Alibaba Cloud RDS PostgreSQL + pgvector

## Agent Architecture
- BaseAgent(abstract) → ReActAgent(abstract, think/act) → ToolCallAgent(abstract, ToolCallingManager, manual tool exec) → YuManus/Academic/CodeCraftsman
- ReAct loop: nextStepPrompt drives LLM decision → thinkForStream → actForStream → repeat until FINISHED or maxSteps
- SSE events: thinking/tool_call/tool_result/step/answer/done/error (only answer persisted to DB)
- Per-request agent creation (state isolation), Schedulers.boundedElastic() for non-blocking SSE
- internalToolExecutionEnabled=false → manual ToolCallingManager.executeToolCalls()
- AgentRouter: LLM intent classifier → code/academic/love/code+academic/general
- AgentOrchestrator: serial academic→code collaboration, handoff event, done event filtered for intermediate agents

## Key Design Patterns
- PgVectorStore id MUST be UUID; two tables: love_app_vectors(@Primary) + academic_vectors(@Qualifier)
- @Lazy on DB beans; ObjectProvider for MCP tools (graceful fallback)
- WorkspaceConfig: {basePath}/{userId}/{agentType}/ isolation; path traversal prevention
- JWT: Bearer header + ?token= (SSE compatible); RateLimitFilter per-user sliding window
- CodeExecutionTool: Docker-only (--cap-drop=ALL --network=none), ProcessBuilder fallback disabled
- MCP: stdio JSON-RPC (npx -y @amap/amap-maps-mcp-server@0.0.8), only YuManusAgent loads amap tools

## RDS & Embedding
- Production: pgm-2ze2aoz075ad3e42mo.pg.rds.aliyuncs.com:5432/vector_rag (华北2北京)
- text-embedding-v2 = 1536 dims (compatible); v3 = max 1024 (NOT compatible)

## Deployment
- Server: 腾讯云轻量 lhins-5lrzf3z6, Ubuntu24.04+Docker29, 140.143.125.84, 2C4G60GB5Mbps
- Docker Compose full containerization; env var key injection; Flyway V1-V5 schema migration
- Security hardened: P0(PB fallback disabled, JWT auth, CORS whitelist), P1(Knife4j toggle, path sanitization, rate limit, session ownership)
- Server SSH: ubuntu / Ry123+++ (2026-08-27 重置过)
- 部署目录: /opt/ry-ai-agent/deploy/ (含 .env, docker-compose.yml, ry-ai-agent-0.0.1-SNAPSHOT.jar)
- Mirror: /etc/docker/daemon.json 用 mirror.ccs.tencentyun.com（docker.io 国内可达）
- 公网 80 端口：腾讯云轻量控制台 → 防火墙 → 添加规则 TCP:80
- 已知坑：Spring Security 拦 /api/actuator/health → app 一直 unhealthy（不影响功能）；修复需在 SecurityConfig 白名单放行
- 升级部署流程：保留 .env、停旧容器、scp 上传新包、解压覆盖、`docker cp` 替换 jar（基础镜像拉不到时复用旧镜像）

## Design Docs (docs/design/)
- project-architecture.md — full architecture with 72 Java class index
- data-flow.md — 5 complete data flow chains with param/return tracing
- feature-deep-dive.md — 7 core feature code walkthroughs
- architecture-review.md — 7 design decision Why/Benefit/Shortage review
- resume.md — 11 technical highlights for resume
- interview-qa.md — 35 interview Q&As across 10 dimensions
