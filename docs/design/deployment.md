# 前端部署方案

## 打包命令

```bash
cd ry-ai-agent-frontend
npm run build
# 产物输出到 dist/ 目录，约 216KB（gzip 后约 70KB）
```

---

## 方案一：静态资源放进后端 static 目录

### 适用场景
- 前后端一体化部署，无需额外服务器
- 开发/测试环境快速验证

### 操作步骤

1. **将 dist/ 产物复制到后端资源目录**

```bash
# 后端静态资源目录（SpringBoot 默认）
# src/main/resources/static/

# 清空旧文件并复制
rm -rf src/main/resources/static/assets
rm -f src/main/resources/static/index.html
cp -r ry-ai-agent-frontend/dist/* src/main/resources/static/
```

2. **后端配置（application.yml）**

```yaml
spring:
  web:
    resources:
      static-locations: classpath:/static/
      add-mappings: true
  mvc:
    # SPA 路由兜底：未匹配的路径返回 index.html
    view:
      prefix: /
      suffix: .html
```

3. **添加 SPA 路由兜底（关键）**

```java
// 新增 src/main/java/com/ry/ryaiagent/config/SpaWebMvcConfig.java
package com.ry.ryaiagent.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class SpaWebMvcConfig implements WebMvcConfigurer {
    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        // 前端路由兜底：/chat/*、/settings 等返回 index.html
        registry.addViewController("/chat/**").setViewName("forward:/index.html");
        registry.addViewController("/settings").setViewName("forward:/index.html");
        registry.setOrder(Ordered.LOWEST_PRECEDENCE);
    }
}
```

4. **访问方式**

```
http://localhost:8123/           → 首页
http://localhost:8123/chat/love-master → 对话页
http://localhost:8123/settings   → 设置页
```

### 优缺点

| 维度 | 评价 |
|------|------|
| 部署复杂度 | ★☆☆ 极低 |
| 前后端耦合 | 高，需重新打包后端才能更新前端 |
| 性能 | 一般，静态资源由 Java 应用服务器托管 |
| 适用 | 开发/测试/小规模内部使用 |

---

## 方案二：独立 Nginx 部署

### 适用场景
- 生产环境
- 前后端独立部署、独立更新
- 需要 CDN 加速

### Nginx 配置

```nginx
server {
    listen 80;
    server_name your-domain.com;

    # ── 前端静态资源 ──
    root /usr/share/nginx/html/ry-ai-agent;
    index index.html;

    # SPA 路由兜底
    location / {
        try_files $uri $uri/ /index.html;
    }

    # 静态资源缓存（带 hash 的文件长期缓存）
    location /assets/ {
        expires 1y;
        add_header Cache-Control "public, immutable";
    }

    # ── API 反向代理 ──
    location /api/ {
        proxy_pass http://127.0.0.1:8123/api/;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;

        # SSE 支持（关键）
        proxy_buffering off;
        proxy_cache off;
        proxy_read_timeout 300s;
        proxy_send_timeout 300s;
        chunked_transfer_encoding on;
        add_header X-Accel-Buffering no;
    }

    # Gzip 压缩
    gzip on;
    gzip_types text/plain text/css application/json application/javascript text/xml;
    gzip_min_length 1024;
}
```

### 部署步骤

```bash
# 1. 打包前端
cd ry-ai-agent-frontend
npm run build

# 2. 上传到服务器
scp -r dist/* user@server:/usr/share/nginx/html/ry-ai-agent/

# 3. 上传 Nginx 配置
scp nginx.conf user@server:/etc/nginx/conf.d/ry-ai-agent.conf

# 4. 重载 Nginx
ssh user@server "nginx -t && nginx -s reload"
```

### 优缺点

| 维度 | 评价 |
|------|------|
| 部署复杂度 | ★★☆ 中等 |
| 前后端解耦 | 完全独立，可分别更新 |
| 性能 | 高，Nginx 静态托管 + Gzip + CDN |
| SSE 支持 | 需配置 proxy_buffering off（已在上方配置中） |
| 适用 | 生产环境 |

---

## SSE 代理注意事项

无论哪种方案，SSE 接口都需要注意：

| 问题 | 方案一 | 方案二 |
|------|--------|--------|
| 代理缓冲 | 无需额外配置 | Nginx 需 `proxy_buffering off` |
| 超时 | SpringBoot 默认足够 | Nginx 需 `proxy_read_timeout 300s` |
| 跨域 | 同源，无跨域 | Nginx 反向代理，同源 |
| Content-Type | 后端直接返回 | 需 `chunked_transfer_encoding on` |

---

## 构建产物清单

```
dist/
├── index.html                    (0.89 KB)
├── vite.svg                      (1.5 KB)
└── assets/
    ├── index-260353a7.js         (113.95 KB, gzip: 44.17 KB)  ← Vue + Router
    ├── index-476030f5.css        (7.43 KB, gzip: 2.16 KB)    ← 全局样式
    ├── ChatView-be762383.js      (41.28 KB, gzip: 16.89 KB)  ← 对话页
    ├── ChatView-4a24e9b9.css     (6.10 KB, gzip: 1.32 KB)
    ├── AppLayout-fa85df6a.js     (4.47 KB, gzip: 1.96 KB)    ← 布局
    ├── AppLayout-02665ba5.css    (5.86 KB, gzip: 1.19 KB)
    ├── SettingsView-9225d459.js  (3.11 KB, gzip: 1.35 KB)    ← 设置页
    ├── SettingsView-98f6a4e7.css (3.12 KB, gzip: 0.78 KB)
    ├── HomeView-7f8f7d94.js      (2.32 KB, gzip: 1.40 KB)    ← 首页
    └── HomeView-9037d14e.css     (3.90 KB, gzip: 0.97 KB)

总计: ~216 KB (gzip 后 ~70 KB)
```
