# =====================================================================
# ry-ai-agent 后端应用镜像
# 基于 Eclipse Temurin JRE 21 (Debian bookworm, 比 Alpine 兼容性更好)
#
# 需要额外安装:
#   - docker CLI: 用于 CodeExecutionTool 动态创建沙箱容器
#   - Node.js 22 + npx: 用于高德地图 MCP Server
# =====================================================================
FROM eclipse-temurin:21-jre-bookworm

LABEL maintainer="ry-ai-agent"

# 时区
ENV TZ=Asia/Shanghai
RUN ln -snf /usr/share/zoneinfo/$TZ /etc/localtime && echo $TZ > /etc/timezone

# ---------- Docker CLI (代码工匠沙箱需要) ----------
RUN apt-get update \
    && apt-get install -y --no-install-recommends \
       ca-certificates curl gnupg lsb-release \
    && install -m 0755 -d /etc/apt/keyrings \
    && curl -fsSL https://download.docker.com/linux/debian/gpg | gpg --dearmor -o /etc/apt/keyrings/docker.gpg \
    && chmod a+r /etc/apt/keyrings/docker.gpg \
    && echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.gpg] \
       https://download.docker.com/linux/debian $(lsb_release -cs) stable" \
       > /etc/apt/sources.list.d/docker.list \
    && apt-get update \
    && apt-get install -y --no-install-recommends docker-ce-cli \
    && rm -rf /var/lib/apt/lists/*

# ---------- Node.js 22 LTS (MCP Server 需要 npx) ----------
RUN curl -fsSL https://deb.nodesource.com/setup_22.x | bash - \
    && apt-get install -y --no-install-recommends nodejs \
    && rm -rf /var/lib/apt/lists/* \
    && node --version && npm --version

# 应用工作目录
WORKDIR /app

# 先复制 JAR（利用 Docker 层缓存）
COPY target/ry-ai-agent-0.0.1-SNAPSHOT.jar app.jar

# 数据卷：workspace 路径对齐宿主机（CodeExecutionTool docker run -v 需要）
VOLUME ["/opt/ry-ai-agent/workspace", "/opt/ry-ai-agent/logs", "/opt/ry-ai-agent/data"]

# 暴露端口
EXPOSE 8123

# 健康检查
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
    CMD curl -f http://localhost:8123/api/actuator/health || exit 1

# 启动
ENTRYPOINT ["java", \
    "-Xms512m", "-Xmx1024m", \
    "-Djava.security.egd=file:/dev/./urandom", \
    "-jar", "app.jar"]
