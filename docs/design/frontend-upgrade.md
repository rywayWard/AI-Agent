# 前端技术栈升级方案

> 版本：1.0 | 日期：2026-08-13

---

## 1. 现有技术栈

| 依赖 | 版本 | 用途 |
|------|------|------|
| vue | ^3.2.47 | 框架 |
| vue-router | ^4.1.6 | 路由 |
| axios | ^1.3.6 | HTTP 请求 |
| @vueuse/head | ^2.0.0 | SEO head |
| vite | ^4.3.9 | 构建工具 |

**缺失**：Element Plus、Pinia、Markdown 渲染、代码高亮、SSE 统一封装

---

## 2. 升级目标

| 新增依赖 | 版本 | 用途 |
|----------|------|------|
| element-plus | ^2.9.x | UI 组件库 |
| @element-plus/icons-vue | ^2.3.x | 图标库 |
| pinia | ^3.x | 状态管理 |
| pinia-plugin-persistedstate | ^4.x | 持久化插件 |
| marked | ^15.x | Markdown 渲染 |
| highlight.js | ^11.x | 代码语法高亮 |
| @vueuse/core | ^12.x | 工具函数 |

---

## 3. 升级步骤

### 3.1 安装依赖

```bash
cd ry-ai-agent-frontend
npm install element-plus @element-plus/icons-vue pinia pinia-plugin-persistedstate marked highlight.js @vueuse/core
```

### 3.2 main.js 改造

```javascript
// 【修改】src/main.js
import { createApp } from 'vue'
import { createPinia } from 'pinia'
import piniaPluginPersistedstate from 'pinia-plugin-persistedstate'
import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'
import * as ElementPlusIconsVue from '@element-plus/icons-vue'
import router from './router'
import App from './App.vue'
import './styles/variables.css'
import './styles/reset.css'
import './styles/global.css'

const app = createApp(App)

// Pinia
const pinia = createPinia()
pinia.use(piniaPluginPersistedstate)
app.use(pinia)

// Element Plus
app.use(ElementPlus, { size: 'default' })

// 注册所有图标
for (const [key, component] of Object.entries(ElementPlusIconsVue)) {
  app.component(key, component)
}

// Router
app.use(router)

app.mount('#app')
```

### 3.3 SSE 统一封装

```javascript
// 【新增】src/api/sse.js

/**
 * 统一 SSE 连接封装
 * @param {string} url - API 路径（不含 baseURL）
 * @param {Object} params - 查询参数
 * @param {Object} callbacks - 回调函数
 * @returns {Object} 控制器 { close, eventSource }
 */
export function createSSEConnection(url, params, callbacks = {}) {
  const API_BASE = import.meta.env.DEV
    ? 'http://localhost:8123/api'
    : '/api'

  const queryString = Object.entries(params)
    .filter(([, v]) => v !== undefined && v !== null)
    .map(([k, v]) => `${encodeURIComponent(k)}=${encodeURIComponent(v)}`)
    .join('&')

  const fullUrl = `${API_BASE}${url}?${queryString}`
  const eventSource = new EventSource(fullUrl)

  const { onMessage, onDone, onError } = callbacks

  eventSource.onmessage = (event) => {
    const data = event.data
    if (data === '[DONE]') {
      onDone?.()
      eventSource.close()
      return
    }
    onMessage?.(data)
  }

  eventSource.onerror = (error) => {
    onError?.(error)
    eventSource.close()
  }

  return {
    close: () => eventSource.close(),
    eventSource,
  }
}
```

### 3.4 API 层重构

```javascript
// 【修改】src/api/index.js
import { createSSEConnection } from './sse'

const API_BASE = import.meta.env.DEV
  ? 'http://localhost:8123/api'
  : '/api'

/**
 * 通用 Agent 对话（SSE 流式）
 * @param {string} agentType - Agent 类型标识
 * @param {string} message - 用户消息
 * @param {Object} options - 额外参数
 * @param {Object} callbacks - SSE 回调
 */
export function chatWithAgent(agentType, message, options = {}, callbacks = {}) {
  const endpointMap = {
    'love-master': '/ai/love_app/chat/sse',
    'code-craftsman': '/ai/code-craftsman/chat',
    'scholar': '/ai/scholar/chat',
    'super-agent': '/ai/manus/chat',
  }

  const url = endpointMap[agentType]
  if (!url) throw new Error(`Unknown agent type: ${agentType}`)

  const params = { message, ...options }
  return createSSEConnection(url, params, callbacks)
}

// 兼容旧接口
export const chatWithLoveApp = (message, chatId) =>
  chatWithAgent('love-master', message, { chatId })

export const chatWithManus = (message) =>
  chatWithAgent('super-agent', message)
```

### 3.5 Pinia Store 设计

```javascript
// 【新增】src/stores/chat.js
import { defineStore } from 'pinia'
import { ref, computed } from 'vue'

export const useChatStore = defineStore('chat', () => {
  // 所有会话
  const conversations = ref({})

  // 当前活跃会话 ID
  const activeId = ref(null)

  // 当前活跃会话
  const activeConversation = computed(() =>
    activeId.value ? conversations.value[activeId.value] : null
  )

  // 当前活跃消息列表
  const activeMessages = computed(() =>
    activeConversation.value?.messages ?? []
  )

  // 创建新会话
  function createConversation(agentType) {
    const id = `${agentType}_${Date.now()}`
    conversations.value[id] = {
      id,
      agentType,
      title: '',
      messages: [],
      status: 'idle',
      createdAt: Date.now(),
      updatedAt: Date.now(),
    }
    activeId.value = id
    return id
  }

  // 添加消息
  function addMessage(conversationId, message) {
    const conv = conversations.value[conversationId]
    if (!conv) return
    conv.messages.push({
      id: Date.now(),
      ...message,
      timestamp: Date.now(),
    })
    conv.updatedAt = Date.now()
  }

  // 更新最后一条 AI 消息（流式追加）
  function appendToLastMessage(conversationId, content) {
    const conv = conversations.value[conversationId]
    if (!conv) return
    const lastMsg = conv.messages[conv.messages.length - 1]
    if (lastMsg && lastMsg.role === 'assistant') {
      lastMsg.content += content
    }
  }

  // 设置会话状态
  function setStatus(conversationId, status) {
    const conv = conversations.value[conversationId]
    if (conv) conv.status = status
  }

  return {
    conversations,
    activeId,
    activeConversation,
    activeMessages,
    createConversation,
    addMessage,
    appendToLastMessage,
    setStatus,
  }
}, {
  persist: {
    key: 'ry-chat-store',
    paths: ['conversations'],
  },
})
```

```javascript
// 【新增】src/stores/app.js
import { defineStore } from 'pinia'
import { ref } from 'vue'

export const useAppStore = defineStore('app', () => {
  const sidebarCollapsed = ref(false)

  function toggleSidebar() {
    sidebarCollapsed.value = !sidebarCollapsed.value
  }

  return { sidebarCollapsed, toggleSidebar }
}, {
  persist: {
    key: 'ry-app-store',
    paths: ['sidebarCollapsed'],
  },
})
```

### 3.6 CSS 变量文件

```css
/* 【新增】src/styles/variables.css */
:root {
  /* Backgrounds */
  --bg-primary: #FFFFFF;
  --bg-secondary: #FBFBFA;
  --bg-tertiary: #F7F6F3;
  --bg-hover: #F1F1EF;
  --bg-active: #E8E7E3;
  --bg-selected: #E8F0FE;

  /* Text */
  --text-primary: #2C2C2A;
  --text-secondary: #5F5E5A;
  --text-tertiary: #9B9B9B;
  --text-disabled: #C4C4C4;
  --text-inverse: #FFFFFF;

  /* Accent */
  --accent-blue: #378ADD;
  --accent-blue-light: #E8F0FE;
  --accent-green: #1D9E75;
  --accent-green-light: #E1F5EE;
  --accent-coral: #D85A30;
  --accent-coral-light: #FAECE7;
  --accent-purple: #7F77DD;
  --accent-purple-light: #EEEDFE;
  --accent-amber: #BA7517;
  --accent-amber-light: #FAEEDA;

  /* Agent Colors */
  --agent-love: #E24B4A;
  --agent-love-light: #FCEBEB;
  --agent-code: #378ADD;
  --agent-code-light: #E8F0FE;
  --agent-scholar: #7F77DD;
  --agent-scholar-light: #EEEDFE;
  --agent-super: #1D9E75;
  --agent-super-light: #E1F5EE;

  /* Border */
  --border-default: #E8E7E3;
  --border-hover: #D3D1C7;
  --border-focus: #378ADD;
  --border-strong: #B4B2A9;

  /* Spacing */
  --space-1: 4px;
  --space-2: 8px;
  --space-3: 12px;
  --space-4: 16px;
  --space-5: 24px;
  --space-6: 32px;
  --space-7: 48px;
  --space-8: 64px;

  /* Radius */
  --radius-sm: 4px;
  --radius-md: 6px;
  --radius-lg: 8px;
  --radius-xl: 12px;
  --radius-full: 9999px;

  /* Shadow */
  --shadow-sm: 0 1px 2px rgba(0,0,0,0.06);
  --shadow-md: 0 2px 8px rgba(0,0,0,0.08);
  --shadow-lg: 0 4px 16px rgba(0,0,0,0.12);

  /* Typography */
  --font-sans: 'Inter', -apple-system, BlinkMacSystemFont, 'Segoe UI', 'PingFang SC', 'Microsoft YaHei', sans-serif;
  --font-mono: 'JetBrains Mono', 'Fira Code', 'Consolas', monospace;

  /* Motion */
  --duration-fast: 150ms;
  --duration-normal: 200ms;
  --duration-slow: 300ms;
  --ease-default: cubic-bezier(0.4, 0, 0.2, 1);

  /* Layout */
  --sidebar-width: 240px;
  --sidebar-collapsed-width: 60px;
  --header-height: 48px;
  --input-height: 56px;
}
```

---

## 4. Vite 配置更新

```javascript
// 【修改】vite.config.js
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import path from 'path'

export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': path.resolve(__dirname, 'src'),
    },
  },
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: 'http://localhost:8123',
        changeOrigin: true,
      },
    },
  },
})
```

---

## 5. 迁移策略

1. **渐进式替换**：先安装新依赖，再逐步替换旧组件
2. **旧页面保留**：在迁移完成前，旧页面仍可通过旧路由访问
3. **API 兼容**：新 API 层封装兼容旧接口签名
4. **样式隔离**：新 CSS 变量体系与旧样式分离，避免冲突

---

## 6. 依赖清单

| 依赖 | 安装命令 | 类型 |
|------|----------|------|
| element-plus | `npm install element-plus` | runtime |
| @element-plus/icons-vue | `npm install @element-plus/icons-vue` | runtime |
| pinia | `npm install pinia` | runtime |
| pinia-plugin-persistedstate | `npm install pinia-plugin-persistedstate` | runtime |
| marked | `npm install marked` | runtime |
| highlight.js | `npm install highlight.js` | runtime |
| @vueuse/core | `npm install @vueuse/core` | runtime |
