# ry-ai-agent Docker 全容器化部署指南

适用服务器：`lhins-5lrzf3z6` / `140.143.125.84`（腾讯云轻量云，北京七区，2C/4G/60GB SSD）

---

## 架构总览

```
┌──────────────────────────────────────────────────────┐
│  宿主机 (Ubuntu 24.04, Docker 29.6.1)                │
│                                                      │
│  ┌──────────┐     ┌──────────────┐                   │
│  │  nginx   │────→│    app       │──┐                │
│  │  :80     │/api │   :8123      │  │ docker.sock    │
│  │ 前端静态  │     │ Spring Boot  │  ↓                │
│  └──────────┘     └──────────────┘ Docker Daemon     │
│                         │                            │
│                    docker run                        │
│                         ↓                            │
│                  ┌──────────────┐                    │
│                  │   sandbox    │ (on-demand)        │
│                  │ 代码执行沙箱  │                    │
│                  └──────────────┘                    │
│                                                      │
│  /opt/ry-ai-agent/                                   │
│  ├── workspace/  (bind mount, 容器内外路径对齐)       │
│  ├── logs/       (bind mount)                        │
│  └── data/       (bind mount)                        │
└──────────────────────────────────────────────────────┘
```

**关键设计**：
- **Docker Socket 挂载**：app 容器挂载 `/var/run/docker.sock`，能通过 `docker run` 创建沙箱兄弟容器
- **路径对齐**：workspace 用 `/opt/ry-ai-agent/workspace`（容器内外同路径），CodeExecutionTool 的 `-v` 挂载有效
- **nginx SSE 透传**：`proxy_buffering off` + 300s 超时，保证 EventSource 长连接

---

## 部署步骤

### Step 1: 服务器初始化

在 Termius 粘贴执行 `init-server.sh`（约 2-3 分钟）：

```bash
cd ~ && \
sudo apt update -y && sudo DEBIAN_FRONTEND=noninteractive apt upgrade -y && \
sudo apt install -y curl wget git unzip htop jq && \
sudo timedatectl set-timezone Asia/Shanghai && \
sudo locale-gen zh_CN.UTF-8 && \
sudo mkdir -p /opt/ry-ai-agent/{deploy,workspace,data,logs} && \
sudo ufw --force reset >/dev/null 2>&1; \
sudo ufw default deny incoming && \
sudo ufw default allow outgoing && \
sudo ufw allow OpenSSH && \
sudo ufw allow 80/tcp comment "nginx" && \
sudo ufw allow 8123/tcp comment "app-debug" && \
sudo ufw --force enable && \
sudo docker version --format '{{.Server.Version}}' && \
df -h /
```

> ⚠️ 注意：防火墙改开 **80**（nginx）而非 8123，8123 仅内部通信。调试时可临时开 8123。

### Step 2: 本地构建 JAR

```bash
# Windows 本地执行
cd D:\WorkBuddy\ry-ai-agent
mvn -DskipTests package
```

### Step 3: 上传部署文件到服务器

```bash
# Windows 本地执行（Git Bash / PowerShell）
# 上传 JAR
scp target/ry-ai-agent-0.0.1-SNAPSHOT.jar ubuntu@140.143.125.84:/opt/ry-ai-agent/deploy/

# 上传全部部署配置
scp docs/deploy/{Dockerfile,Dockerfile.sandbox,Dockerfile.frontend,docker-compose.yml,nginx.conf,.env.template} ubuntu@140.143.125.84:/opt/ry-ai-agent/deploy/

# 上传前端源码（Dockerfile.frontend 会构建）
scp -r ry-ai-agent-frontend ubuntu@140.143.125.84:/opt/ry-ai-agent/deploy/
```

### Step 4: 构建沙箱镜像

```bash
# SSH 到服务器执行
cd /opt/ry-ai-agent/deploy
sudo docker build -t code-craftsman-sandbox:latest -f Dockerfile.sandbox .
```

> 耗时 5-10 分钟（下载 Go/Rust/Node/JDK 等编译器），只构建一次。

### Step 5: 配置环境变量

```bash
cd /opt/ry-ai-agent/deploy
cp .env.template .env
sudo nano .env
```

**必须填写**：
| 变量 | 说明 |
|---|---|
| `DASHSCOPE_API_KEY` | 通义千问 API Key |
| `DB_URL` | RDS 连接（**用新实例，不要和本地共用！**） |
| `DB_USERNAME` / `DB_PASSWORD` | 数据库账号 |
| `JWT_SECRET` | 随机 32+ 字符，`openssl rand -base64 48` 生成 |
| `ADMIN_PASSWORD` | 管理员密码 |

### Step 6: 启动

```bash
cd /opt/ry-ai-agent/deploy
sudo docker compose up -d --build
```

### Step 7: Smoke Test

```bash
# 1. 检查容器状态
sudo docker compose ps

# 2. 检查后端健康
curl http://localhost:8123/api/actuator/health

# 3. 检查前端
curl http://localhost:80

# 4. 登录获取 JWT
curl -X POST http://localhost:8123/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"你的ADMIN_PASSWORD"}'

# 5. 测试 SSE（浏览器访问）
# http://140.143.125.84 → 打开恋爱大师聊天
```

---

## 常用运维命令

```bash
# 查看日志
sudo docker compose logs -f app          # 后端日志
sudo docker compose logs -f nginx        # 前端/nginx 日志

# 重启
sudo docker compose restart app

# 重新构建并启动（代码更新后）
sudo docker compose up -d --build app

# 停止
sudo docker compose down

# 磁盘空间
df -h /
sudo docker system df                    # Docker 占用
sudo docker image prune -f               # 清理无用镜像
```

---

## 文件清单

| 文件 | 用途 |
|---|---|
| `init-server.sh` | 服务器初始化（不装 JDK，全容器化） |
| `Dockerfile` | 后端应用镜像（JRE 21 + docker CLI + Node.js） |
| `Dockerfile.sandbox` | 代码工匠沙箱镜像（Python/C++/Go/Rust/Java/TS/SQL） |
| `Dockerfile.frontend` | 前端 nginx 镜像（Vue build + 反代） |
| `nginx.conf` | Nginx 配置（SSE 透传 + SPA 路由） |
| `docker-compose.yml` | 编排文件（nginx + app，sandbox 按需创建） |
| `.env.template` | 环境变量模板 |

---

## ⚠️ 部署前必做（老板硬性要求）

1. **新购独立 RDS 实例** — 本地和云共用 RDS 会污染数据
2. **SSH 改密钥登录** — 当前密码偏弱，上线后改密钥 + 禁密码
3. **HTTPS** — 生产环境建议加 Let's Encrypt（nginx 容器内 certbot 或前置 CDN）
