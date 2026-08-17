# 页面结构与路由设计

> 版本：1.0 | 日期：2026-08-13

---

## 1. 整体架构

采用 **App Shell** 模式，所有页面共享侧边栏 + 顶栏布局，仅主内容区切换。

```
AppLayout
├── AppSidebar (左侧导航)
├── AppMain
│   ├── AppHeader (顶部标题栏)
│   └── RouterView (主内容区)
```

---

## 2. 路由表

| 路径 | 组件 | 名称 | 说明 |
|------|------|------|------|
| `/` | `HomeView` | home | 首页 Dashboard |
| `/chat/love-master` | `ChatView` | love-master | 恋爱大师对话 |
| `/chat/code-craftsman` | `ChatView` | code-craftsman | 代码工匠对话 |
| `/chat/scholar` | `ChatView` | scholar | 学术研究员对话 |
| `/chat/super-agent` | `ChatView` | super-agent | 超级智能体对话 |
| `/settings` | `SettingsView` | settings | 设置页 |

> **关键设计**：所有 Agent 对话共用同一个 `ChatView` 组件，通过路由参数 `agentType` 区分不同 Agent 的 UI 配置（颜色、提示词、API 端点等）。

---

## 3. 组件树

```
src/
├── layouts/
│   └── AppLayout.vue              # 主布局（侧边栏 + 内容区）
├── views/
│   ├── HomeView.vue               # 首页
│   ├── ChatView.vue               # 通用对话页（接收 agentType 参数）
│   └── SettingsView.vue           # 设置页
├── components/
│   ├── sidebar/
│   │   ├── AppSidebar.vue         # 侧边栏容器
│   │   ├── SidebarNav.vue         # 导航列表
│   │   └── SidebarRecent.vue      # 最近对话
│   ├── chat/
│   │   ├── ChatContainer.vue      # 对话容器（消息列表 + 输入框）
│   │   ├── MessageList.vue        # 消息列表（虚拟滚动）
│   │   ├── MessageItem.vue        # 单条消息
│   │   ├── MessageBubble.vue      # 消息气泡
│   │   ├── ThinkingBlock.vue      # Agent 思考/工具调用折叠块
│   │   ├── CodeBlock.vue          # 代码块（语法高亮）
│   │   └── ChatInput.vue          # 输入框 + 发送按钮
│   ├── home/
│   │   ├── AgentCard.vue          # Agent 选择卡片
│   │   └── QuickStart.vue         # 快速开始区域
│   └── common/
│       ├── AppHeader.vue          # 顶部标题栏
│       ├── AgentAvatar.vue        # Agent 头像（按类型着色）
│       └── EmptyState.vue         # 空状态占位
├── stores/
│   ├── chat.js                    # 对话状态管理（Pinia）
│   ├── agent.js                   # Agent 配置管理
│   └── app.js                     # 应用全局状态（侧边栏折叠等）
├── api/
│   ├── index.js                   # API 基础配置
│   └── sse.js                     # SSE 统一封装
├── composables/
│   ├── useChat.js                 # 对话逻辑 composable
│   ├── useSSE.js                  # SSE 连接 composable
│   └── useAgentConfig.js          # Agent 配置 composable
├── config/
│   └── agents.js                  # Agent 配置常量
├── router/
│   └── index.js                   # 路由配置
├── styles/
│   ├── variables.css              # CSS 变量（设计令牌）
│   ├── reset.css                  # CSS 重置
│   └── global.css                 # 全局样式
├── App.vue
└── main.js
```

---

## 4. 页面详细设计

### 4.1 首页 (HomeView)

```
┌─────────────────────────────────────────────────────┐
│ [Sidebar]  │  Welcome to StarNebula AI              │
│            │                                         │
│ Home       │  ┌──────────┐ ┌──────────┐            │
│ Love       │  │  Agent   │ │  Agent   │            │
│ Code       │  │  Card 1  │ │  Card 2  │            │
│ Scholar    │  └──────────┘ └──────────┘            │
│ Super      │                                         │
│            │  ┌──────────┐ ┌──────────┐            │
│ ──────     │  │  Agent   │ │  Agent   │            │
│ Recent     │  │  Card 3  │ │  Card 4  │            │
│  chat1     │  └──────────┘ └──────────┘            │
│  chat2     │                                         │
│            │  Quick Start: 输入问题直接开始对话...    │
│ Settings   │  ┌─────────────────────────────────┐   │
│            │  │ Ask any agent...            [↑]  │   │
│            │  └─────────────────────────────────┘   │
└─────────────────────────────────────────────────────┘
```

- 4 个 Agent 卡片 2x2 网格布局
- 每个卡片包含：Agent 头像、名称、简介、左侧色条
- 底部快速输入框，可选择 Agent 或默认使用 Super Agent

### 4.2 对话页 (ChatView)

```
┌─────────────────────────────────────────────────────┐
│ [Sidebar]  │ Code Craftsman              ReAct Agent│
│            │─────────────────────────────────────────│
│            │                                         │
│            │  [User] 帮我重构 UserService 类...      │
│            │                                         │
│            │  [AI - Thinking ▾]                      │
│            │  ├ 正在分析代码结构...                    │
│            │  ├ Tool: file_read → UserService.java   │
│            │  └ 发现 3 处 SRP 违规...                │
│            │                                         │
│            │  [AI] 重构后的代码如下...                │
│            │                                         │
│            │─────────────────────────────────────────│
│            │  ┌───────────────────────────────┐ [↑]  │
│            │  │ Ask Code Craftsman...          │      │
│            │  └───────────────────────────────┘      │
└─────────────────────────────────────────────────────┘
```

- Agent 头部显示名称 + 类型标签
- ThinkingBlock 可折叠展开，显示 Agent 推理过程
- 输入框 placeholder 根据当前 Agent 动态变化

### 4.3 设置页 (SettingsView)

- 模型配置（LLM 选择、Temperature）
- MCP 服务管理
- 主题切换（预留暗色模式）
- 关于信息

---

## 5. Agent 配置常量

```javascript
// config/agents.js
export const AGENT_CONFIG = {
  'love-master': {
    name: '恋爱大师',
    description: '智能情感顾问，帮你解答恋爱烦恼',
    icon: 'Heart',
    color: '#E24B4A',
    colorLight: '#FCEBEB',
    type: 'chat',        // 简单对话模式
    placeholder: '告诉我你的恋爱问题...',
    apiEndpoint: '/ai/love_app/chat/sse',
    apiParams: ['message', 'chatId'],
  },
  'code-craftsman': {
    name: '代码工匠',
    description: '专业代码助手，帮你编写、重构、调试代码',
    icon: 'Monitor',
    color: '#378ADD',
    colorLight: '#E8F0FE',
    type: 'react',       // ReAct Agent 模式
    placeholder: '输入代码问题，我来帮你...',
    apiEndpoint: '/ai/code-craftsman/chat',
    apiParams: ['message'],
  },
  'scholar': {
    name: '学术研究员',
    description: '学术搜索助手，帮你检索论文、分析文献',
    icon: 'Reading',
    color: '#7F77DD',
    colorLight: '#EEEDFE',
    type: 'react',
    placeholder: '输入学术问题，我来帮你检索...',
    apiEndpoint: '/ai/scholar/chat',
    apiParams: ['message'],
  },
  'super-agent': {
    name: '超级智能体',
    description: '全能型AI助手，解决各类专业问题',
    icon: 'Cpu',
    color: '#1D9E75',
    colorLight: '#E1F5EE',
    type: 'react',
    placeholder: '有什么可以帮你的？',
    apiEndpoint: '/ai/manus/chat',
    apiParams: ['message'],
  },
}
```

---

## 6. 数据流

```
用户输入 → ChatInput.vue
  → useChat(agentType) composable
    → useSSE(endpoint, params) composable
      → EventSource 连接
        → onMessage → chat store (Pinia)
          → MessageList.vue (响应式更新)
```

### Pinia Store 设计

```javascript
// stores/chat.js
{
  conversations: {
    'love-master_abc123': {
      id: 'abc123',
      agentType: 'love-master',
      title: 'How to impress...',
      messages: [
        { id, role: 'user'|'assistant'|'thinking', content, timestamp, toolCalls? }
      ],
      status: 'idle' | 'streaming' | 'error',
      createdAt,
      updatedAt,
    }
  },
  activeConversationId: null,
}
```
