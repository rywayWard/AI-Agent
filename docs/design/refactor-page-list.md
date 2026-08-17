# 待重构页面清单

> 日期：2026-08-13 | 阶段：1.1 分析与设计

---

## 1. 现有页面清单

| 页面 | 文件 | 路由 | 当前风格 | 问题 |
|------|------|------|----------|------|
| **首页** | `views/Home.vue` | `/` | 赛博朋克（霓虹/暗色/Orbitron字体） | 1. 整体暗色风格与 Notion/LifeOS 不符；2. 卡片入口模式无法承载多 Agent；3. 无侧边栏；4. 依赖 Orbitron 字体加载慢 |
| **恋爱大师** | `views/LoveMaster.vue` | `/love-master` | 粉色系顶栏 + 白底聊天 | 1. 每个Agent独立页面，无共享布局；2. 顶栏+底部Footer占用空间；3. SSE逻辑内联在页面组件中；4. 消息无Markdown渲染 |
| **超级智能体** | `views/SuperAgent.vue` | `/super-agent` | 蓝色系顶栏 + 白底聊天 | 1. 与LoveMaster结构几乎重复；2. 气泡分片逻辑（messageBuffer）耦合在视图层；3. 无ReAct思考过程展示；4. 无工具调用展示 |

## 2. 待重构组件清单

| 组件 | 文件 | 问题 |
|------|------|------|
| **ChatRoom** | `components/ChatRoom.vue` | 1. 使用absolute定位的输入框，高度计算不灵活；2. 无Markdown渲染；3. 无代码高亮；4. 无ThinkingBlock折叠 |
| **AppFooter** | `components/AppFooter.vue` | 新布局中不再需要独立Footer（信息可移至侧边栏底部） |
| **AiAvatarFallback** | `components/AiAvatarFallback.vue` | 使用emoji而非SVG图标，需升级为Agent专属头像 |
| **HelloWorld** | `components/HelloWorld.vue` | Vite脚手架残留，删除 |

## 3. 待重构基础设施

| 文件 | 问题 |
|------|------|
| `App.vue` | 全局样式硬编码，需替换为CSS变量体系 |
| `main.js` | 未引入Element Plus、Pinia，需全面改造 |
| `style.css` | Vite默认样式残留，需删除 |
| `api/index.js` | SSE封装仅支持GET，需统一为JSON格式解析 |
| `router/index.js` | 扁平路由，需改为嵌套布局路由 |
| `vite.config.js` | 缺少SCSS支持、API代理配置 |
| `index.html` | 标题/描述为旧版"鱼皮"品牌，需更新 |

## 4. 重构目标架构

```
重构前（3个独立页面）：
  Home.vue ──→ LoveMaster.vue
           └─→ SuperAgent.vue

重构后（App Shell + 通用对话页）：
  AppLayout.vue
  ├── AppSidebar.vue     (左侧 240px)
  │   ├── Agent 导航列表
  │   ├── 会话历史
  │   └── 设置入口
  └── AppMain.vue
      ├── HomeView.vue    (首页 Dashboard)
      ├── ChatView.vue    (通用对话页，agentType参数化)
      └── SettingsView.vue
```

## 5. 新增页面清单

| 页面 | 路由 | 说明 |
|------|------|------|
| **首页** | `/` | Agent选择卡片 + 快速输入框 |
| **恋爱大师对话** | `/chat/love-master` | 通用ChatView，agentType=love-master |
| **代码工匠对话** | `/chat/code-craftsman` | 通用ChatView，agentType=code-craftsman（Phase 2） |
| **学术研究员对话** | `/chat/scholar` | 通用ChatView，agentType=scholar（Phase 3） |
| **超级智能体对话** | `/chat/super-agent` | 通用ChatView，agentType=super-agent |
| **设置** | `/settings` | 模型配置、MCP管理、主题切换 |

## 6. 删除清单

| 文件 | 操作 |
|------|------|
| `components/HelloWorld.vue` | 删除 |
| `style.css` | 删除（被 theme.scss 替代） |
| `components/AppFooter.vue` | 删除（功能合并至侧边栏） |
