# 云服务器部署指南（v9 上线部署版）

> 适用对象：首次在阿里云/腾讯云 Linux 服务器部署本项目

---

## 一、部署架构总览

```
用户浏览器
    │
    ▼
Nginx (80/443) ── 静态文件（Vue 前端）
    │
    ▼ /api 代理
Spring Boot (8123) ── 后端 API
    │
    ├── 阿里云 RDS PostgreSQL (新实例，pgvector)
    ├── DashScope API (qwen-plus)
    └── 高德 MCP (npx + amap-maps-mcp-server)
```

---

## 二、云服务器准备

### 2.1 购买云服务器

| 项目 | 推荐配置 |
|---|---|
| 规格 | 2C4G 起（4C8G 更稳） |
| 系统 | Ubuntu 22.04 / CentOS 7.9 |
| 磁盘 | 40G SSD（系统盘） + 50G 数据盘（可选） |
| 网络 | 公网带宽 5Mbps 起 |

### 2.2 安全组开放端口

| 端口 | 用途 |
|---|---|
| 22 | SSH 登录 |
| 80 | Nginx HTTP |
| 443 | Nginx HTTPS（推荐） |

**8123 不要对外暴露**，只通过 Nginx 反向代理访问。

### 2.3 SSH 登录

```bash
ssh root@你的服务器IP
```

---

## 三、云服务器安装基础环境

### 3.1 安装 JDK 21

```bash
# Ubuntu
sudo apt update
sudo apt install -y openjdk-21-jdk

# CentOS
sudo yum install -y java-21-openjdk-devel

# 验证
java -version
# 应输出 openjdk version "21.x.x"
```

### 3.2 安装 Node.js 18+（MCP 需要 npx）

```bash
# 使用 nvm 安装（推荐）
curl -o- https://raw.githubusercontent.com/nvm-sh/nvm/v0.39.7/install.sh | bash
source ~/.bashrc
nvm install 18
nvm use 18

# 验证
node -v    # v18.x.x
npx -v     # 9.x.x
```

### 3.3 安装 Docker（代码沙箱需要）

```bash
# Ubuntu
sudo apt install -y docker.io
sudo systemctl start docker
sudo systemctl enable docker

# CentOS
sudo yum install -y yum-utils
sudo yum-config-manager --add-repo https://download.docker.com/linux/centos/docker-ce.repo
sudo yum install -y docker-ce docker-ce-cli containerd.io
sudo systemctl start docker
sudo systemctl enable docker

# 验证
docker --version
```

### 3.4 构建代码沙箱 Docker 镜像

> 当前 `docker.enabled=false`，代码工匠使用本地降级模式（仅支持 Python/JS/Java/SQL）。
> 如需完整沙箱（支持 C++/Go/Rust 等），需构建镜像：

```bash
# 创建 Dockerfile
cat > /tmp/Dockerfile << 'EOF'
FROM ubuntu:22.04
RUN apt-get update && apt-get install -y \
    python3 python3-pip \
    nodejs npm \
    gcc g++ default-jdk \
    golang-go rustc \
    sqlite3 \
    && rm -rf /var/lib/apt/lists/*
RUN useradd -m sandbox
USER sandbox
WORKDIR /home/sandbox
EOF

# 构建镜像
docker build -t code-craftsman-sandbox:latest /tmp/

# 验证
docker images | grep code-craftsman-sandbox
```

### 3.5 安装 Nginx

```bash
# Ubuntu
sudo apt install -y nginx
sudo systemctl start nginx
sudo systemctl enable nginx

# CentOS
sudo yum install -y nginx
sudo systemctl start nginx
sudo systemctl enable nginx

# 验证
nginx -v
```

---

## 四、创建新 RDS 实例（必须，不能与本地共用）

### 4.1 阿里云 RDS 控制台

1. 创建新 PostgreSQL 实例（16 版本，基础版 1C2G 够用）
2. 创建数据库：`vector_rag`
3. 创建账号：`prod_user` / 设强密码
4. 白名单：**只加云服务器内网 IP**（不要加本地 IP）

### 4.2 启用 pgvector

```bash
# 用 psql 或阿里云 DMS 连上新实例
psql -h 新实例内网地址 -U prod_user -d vector_rag

# 执行
CREATE EXTENSION IF NOT EXISTS vector;
\q
```

> Flyway 会自动建表，不需要手动建。

---

## 五、本地打 JAR 包

### 5.1 打后端 JAR

```bash
cd D:\WorkBuddy\ry-ai-agent

# Maven 打包（跳过测试）
.\mvnw.cmd package -DskipTests

# 产物位置
ls target/ry-ai-agent-0.0.1-SNAPSHOT.jar
```

### 5.2 打前端静态文件

```bash
cd D:\WorkBuddy\ry-ai-agent\ry-ai-agent-frontend

# 安装依赖
npm install

# 生产构建
npm run build

# 产物位置
ls dist/index.html
```

---

## 六、上传到云服务器

### 6.1 创建目录

```bash
# 在云服务器上
sudo mkdir -p /opt/ry-ai-agent
sudo chown $USER:$USER /opt/ry-ai-agent
```

### 6.2 上传文件

```bash
# 在本地电脑执行（不是云服务器）

# 上传后端 JAR
scp target/ry-ai-agent-0.0.1-SNAPSHOT.jar root@你的服务器IP:/opt/ry-ai-agent/

# 上传前端静态文件
scp -r ry-ai-agent-frontend/dist/* root@你的服务器IP:/opt/ry-ai-agent/frontend/
```

---

## 七、设置环境变量

在云服务器上创建环境变量文件：

```bash
cat > /opt/ry-ai-agent/.env << 'EOF'
# ==================== 数据库（新 RDS 实例）====================
DB_URL=jdbc:postgresql://你的新RDS内网地址:5432/vector_rag
DB_USERNAME=prod_user
DB_PASSWORD=你的RDS强密码

# ==================== DashScope ====================
DASHSCOPE_API_KEY=你的DashScope-API-Key

# ==================== 安全配置（必须修改！）====================
JWT_SECRET=至少32字符的随机字符串-建议用openssl生成
ADMIN_USERNAME=admin
ADMIN_PASSWORD=你的管理员强密码

# ==================== CORS ====================
CORS_ALLOWED_ORIGINS=https://你的域名,http://你的域名

# ==================== Swagger ====================
SWAGGER_PUBLIC=false

# ==================== MCP 高德地图 ====================
MCP_ENABLED=true
MCP_NPX_CMD=npx
AMAP_MAPS_API_KEY=你的高德地图Key

# ==================== Docker 沙箱 ====================
# 如果已构建 Docker 镜像，改为 true
# 当前用本地降级模式
EOF

# 生成强 JWT 密钥
openssl rand -base64 48
# 把输出替换到 .env 的 JWT_SECRET 行

# 保护 .env 文件权限
chmod 600 /opt/ry-ai-agent/.env
```

---

## 八、配置 Nginx 反向代理

```bash
cat > /etc/nginx/sites-available/ry-ai-agent << 'EOF'
server {
    listen 80;
    server_name 你的域名或服务器IP;

    # 前端静态文件
    root /opt/ry-ai-agent/frontend;
    index index.html;

    # Vue Router history 模式
    location / {
        try_files $uri $uri/ /index.html;
    }

    # 后端 API 反向代理
    location /api {
        proxy_pass http://127.0.0.1:8123;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;

        # SSE 必需：关闭缓冲
        proxy_buffering off;
        proxy_cache off;
        proxy_read_timeout 300s;
    }
}
EOF

# 启用站点
sudo ln -sf /etc/nginx/sites-available/ry-ai-agent /etc/nginx/sites-enabled/

# 删除默认站点（可选）
sudo rm -f /etc/nginx/sites-enabled/default

# 检查配置
sudo nginx -t

# 重载
sudo nginx -s reload
```

---

## 九、启动后端服务

### 9.1 手动启动（首次测试用）

```bash
cd /opt/ry-ai-agent

# 加载环境变量
source .env
export DB_URL DB_USERNAME DB_PASSWORD DASHSCOPE_API_KEY \
       JWT_SECRET ADMIN_USERNAME ADMIN_PASSWORD \
       CORS_ALLOWED_ORIGINS SWAGGER_PUBLIC \
       MCP_ENABLED MCP_NPX_CMD AMAP_MAPS_API_KEY

# 启动
java -jar ry-ai-agent-0.0.1-SNAPSHOT.jar

# 看到日志 "Started RyAiAgentApplication" 表示成功
# Ctrl+C 停止
```

### 9.2 systemd 守护进程（正式部署）

```bash
cat > /etc/systemd/system/ry-ai-agent.service << 'EOF'
[Unit]
Description=Ry AI Agent Backend
After=network.target

[Service]
Type=simple
User=root
WorkingDirectory=/opt/ry-ai-agent
EnvironmentFile=/opt/ry-ai-agent/.env
ExecStart=/usr/bin/java -jar /opt/ry-ai-agent/ry-ai-agent-0.0.1-SNAPSHOT.jar
Restart=on-failure
RestartSec=10
StandardOutput=journal
StandardError=journal

[Install]
WantedBy=multi-user.target
EOF

# 启动
sudo systemctl daemon-reload
sudo systemctl start ry-ai-agent
sudo systemctl enable ry-ai-agent

# 查看日志
sudo journalctl -u ry-ai-agent -f

# 常用命令
sudo systemctl status ry-ai-agent   # 查看状态
sudo systemctl restart ry-ai-agent  # 重启
sudo systemctl stop ry-ai-agent     # 停止
```

---

## 十、验证部署

### 10.1 后端健康检查

```bash
# 在云服务器上
curl http://127.0.0.1:8123/api/auth/login \
  -X POST \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"你的ADMIN_PASSWORD"}'
# 应返回 JWT Token
```

### 10.2 前端访问

浏览器打开 `http://你的服务器IP`，应看到登录页面。

### 10.3 RDS 连接验证

```bash
# 在云服务器上安装 psql
sudo apt install -y postgresql-client

# 连接新 RDS
psql -h 你的新RDS内网地址 -U prod_user -d vector_rag -c "\dt"
# 应看到：agent_session, session_message, love_app_vectors, academic_vectors, app_user, flyway_schema_history
```

---

## 十一、更新部署（后续迭代）

```bash
# 1. 本地打新包
.\mvnw.cmd package -DskipTests

# 2. 上传
scp target/ry-ai-agent-0.0.1-SNAPSHOT.jar root@服务器IP:/opt/ry-ai-agent/

# 3. 重启服务
ssh root@服务器IP "sudo systemctl restart ry-ai-agent"
```

---

## 十二、环境变量速查表

| 环境变量 | 必须 | 示例值 | 说明 |
|---|---|---|---|
| `DB_URL` | ✅ | `jdbc:postgresql://pgm-xxx.rwlb.rds.aliyuncs.com:5432/vector_rag` | 新 RDS 实例地址 |
| `DB_USERNAME` | ✅ | `prod_user` | RDS 用户名 |
| `DB_PASSWORD` | ✅ | `强密码` | RDS 密码 |
| `DASHSCOPE_API_KEY` | ✅ | `sk-5aa9...` | DashScope API Key |
| `JWT_SECRET` | ✅ | `openssl rand -base64 48` | 至少 32 字符，生产必须强随机 |
| `ADMIN_USERNAME` | ✅ | `admin` | 管理员用户名 |
| `ADMIN_PASSWORD` | ✅ | `强密码` | 管理员密码 |
| `CORS_ALLOWED_ORIGINS` | ✅ | `https://your-domain.com` | 允许的前端域名 |
| `SWAGGER_PUBLIC` | ❌ | `false` | 生产环境关闭 Swagger |
| `MCP_ENABLED` | ❌ | `true` | 高德地图功能 |
| `MCP_NPX_CMD` | ❌ | `npx` | Linux 用 npx（不是 npx.cmd） |
| `AMAP_MAPS_API_KEY` | ❌ | `你的key` | 高德地图 API Key |
| `CORS_ALLOW_LOCALHOST_PATTERN` | ❌ | `false` | 生产关闭 localhost CORS |

---

## 十三、常见问题

### Q: 启动报 JWT_SECRET 不足 32 字节
A: `JWT_SECRET` 必须至少 32 字符。用 `openssl rand -base64 48` 生成。

### Q: MCP 启动失败（npx 找不到）
A: 确保 Node.js 已安装，`MCP_NPX_CMD=npx`（Linux 下不是 `npx.cmd`）。

### Q: SSE 接口超时断开
A: Nginx 的 `proxy_read_timeout` 已设为 300s，通常够用。如仍超时可加大。

### Q: 前端页面空白
A: 检查 `dist/` 文件是否正确上传到 `/opt/ry-ai-agent/frontend/`，Nginx root 路径是否匹配。

### Q: 数据库连不上
A: 检查 RDS 白名单是否加了云服务器内网 IP，`DB_URL` 是否用了内网地址。
