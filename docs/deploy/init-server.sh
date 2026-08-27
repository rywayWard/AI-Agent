#!/bin/bash
# =====================================================================
# Ubuntu 24.04 服务器初始化脚本 - ry-ai-agent Docker 全容器化部署
# 适用实例: lhins-5lrzf3z6 (140.143.125.84, 北京七区)
# 用户: ubuntu (sudo 权限)
# 已预装: Docker 29.6.1, Docker Compose v5.3.1
# 不装 JDK — Java 环境全在容器里
# 预计耗时: 2-3 分钟 (apt upgrade 视网络而定)
# =====================================================================
set -e

CYAN='\033[0;36m'; GREEN='\033[0;32m'; YELLOW='\033[1;33m'; NC='\033[0m'
log() { echo -e "${CYAN}[$1/$TOTAL]${NC} $2"; }
ok()  { echo -e "${GREEN}  ✓${NC} $2"; }
warn(){ echo -e "${YELLOW}  !${NC} $2"; }

TOTAL=7

# ---------- [1/7] 系统更新 ----------
log 1 "系统更新（apt update + upgrade）..."
sudo apt update -y
sudo DEBIAN_FRONTEND=noninteractive apt upgrade -y
ok "系统更新完成"

# ---------- [2/7] 常用工具 ----------
log 2 "安装常用工具 (curl/wget/git/unzip/htop/jq)..."
sudo apt install -y curl wget git unzip htop jq
ok "工具已装"

# ---------- [3/7] 时区 + locale ----------
log 3 "配置时区 Asia/Shanghai + 中文 locale..."
sudo timedatectl set-timezone Asia/Shanghai
sudo locale-gen zh_CN.UTF-8
sudo update-locale LANG=zh_CN.UTF-8
ok "时区 + locale 完成"

# ---------- [4/7] 部署目录 ----------
log 4 "创建部署目录 /opt/ry-ai-agent/..."
sudo mkdir -p /opt/ry-ai-agent/{deploy,workspace,data,logs}
ok "/opt/ry-ai-agent 目录结构就绪"

# ---------- [5/7] 防火墙 ----------
log 5 "防火墙 ufw 配置 (OpenSSH + 8123)..."
sudo ufw --force reset >/dev/null 2>&1 || true
sudo ufw default deny incoming
sudo ufw default allow outgoing
sudo ufw allow OpenSSH
sudo ufw allow 8123/tcp comment "ry-ai-agent"
sudo ufw --force enable
sudo ufw status verbose
ok "防火墙已启用"

# ---------- [6/7] Docker 验证 ----------
log 6 "验证 Docker daemon + Compose..."
sudo docker version --format '{{.Server.Version}}'
sudo docker compose version
sudo docker ps
ok "Docker 工作正常"

# ---------- [7/7] 磁盘空间 ----------
log 7 "磁盘空间检查..."
df -h /
echo
warn "提醒: 60GB 系统盘不大, 监控 /opt/ry-ai-agent 占用"
warn "提醒: 5Mbps 带宽偏小, 大 PDF 报告下载慢"

echo
echo "============================================================"
ok "服务器初始化完成, 宿主机零 Java 依赖"
echo "============================================================"
echo
echo "下一步:"
echo "  1. 上传部署文件: scp -r docs/deploy/* ubuntu@140.143.125.84:/opt/ry-ai-agent/deploy/"
echo "  2. 配置环境变量: sudo nano /opt/ry-ai-agent/deploy/.env"
echo "  3. 构建并启动: cd /opt/ry-ai-agent/deploy && sudo docker compose up -d --build"
echo
