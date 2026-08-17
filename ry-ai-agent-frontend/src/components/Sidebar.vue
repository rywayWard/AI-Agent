<!-- 【修改】src/components/Sidebar.vue -->
<!-- Notion/LifeOS 风格侧边栏：品牌标识 + 智能体列表 + 会话历史（按agent_type分组）+ 右键菜单 + 设置入口 -->
<script setup>
import { ref, computed, onMounted, onUnmounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { listSessions, createSession, deleteSession, updateSessionTitle } from '@/api'

const props = defineProps({
  collapsed: {
    type: Boolean,
    default: false,
  },
  mobile: {
    type: Boolean,
    default: false,
  },
})

const emit = defineEmits(['toggle', 'session-selected'])

const route = useRoute()
const router = useRouter()

// 智能助手（默认入口）
const smartAssistant = {
  key: 'smart-assistant',
  label: '智能助手',
  icon: '✦',
  color: 'var(--agent-super)',
  bgColor: 'var(--agent-super-bg)',
  agentType: 'smart_assistant',
}

// 专家列表（折叠分组）
const experts = [
  {
    key: 'love-master',
    label: '恋爱大师',
    icon: '♡',
    color: 'var(--agent-love)',
    bgColor: 'var(--agent-love-bg)',
    agentType: 'love_app',
  },
  {
    key: 'code-craftsman',
    label: '代码工匠',
    icon: '⚙',
    color: 'var(--agent-code)',
    bgColor: 'var(--agent-code-bg)',
    agentType: 'code_craftsman',
  },
  {
    key: 'scholar',
    label: '学术研究员',
    icon: '◈',
    color: 'var(--agent-scholar)',
    bgColor: 'var(--agent-scholar-bg)',
    agentType: 'academic_researcher',
  },
  {
    key: 'super-agent',
    label: '超级智能体',
    icon: '✦',
    color: 'var(--agent-super)',
    bgColor: 'var(--agent-super-bg)',
    agentType: 'yu_manus',
  },
]

// 全部智能体（用于会话列表查询）
const agents = [smartAssistant, ...experts]

// 专家分组折叠状态
const expertsExpanded = ref(false)

// 会话列表数据（按 agentType 分组）
const sessionsMap = ref({})

// 当前选中的会话 ID
const currentSessionId = ref('')

// 右键菜单状态
const contextMenu = ref({
  visible: false,
  x: 0,
  y: 0,
  session: null,
})

// 重命名状态
const renamingSessionId = ref('')
const renamingTitle = ref('')

// hover 会话项时显示操作按钮
const hoveredSessionId = ref('')

const currentAgent = computed(() => {
  return route.params.agentType || ''
})

const isHome = computed(() => route.name === 'home')
const isSettings = computed(() => route.name === 'settings')

// 获取会话显示标题（兜底：title="新对话"时取第一条用户消息）
const getDisplayTitle = (chat) => {
  if (!chat) return '新对话'
  const title = chat.title || ''
  // 如果标题不是默认值，直接使用
  if (title && title !== '新对话') {
    return title
  }
  // 标题是默认值，尝试用第一条用户消息做兜底
  if (chat.firstUserMessage) {
    return chat.firstUserMessage.replace(/\n/g, ' ').trim()
  }
  return '新对话'
}

// 获取当前 agentType 对应的会话列表
const currentAgentSessions = computed(() => {
  const agentKey = currentAgent.value
  const agent = agents.find(a => a.key === agentKey)
  if (!agent) return []
  return sessionsMap.value[agent.agentType] || []
})

// 加载所有 agentType 的会话列表
const loadSessions = async () => {
  for (const agent of agents) {
    try {
      const res = await listSessions(agent.agentType)
      sessionsMap.value[agent.agentType] = res.data || []
    } catch (e) {
      console.error(`Failed to load sessions for ${agent.agentType}:`, e)
      sessionsMap.value[agent.agentType] = []
    }
  }
}

// 新建对话
const startNewChat = async (agentKey) => {
  const agent = agents.find(a => a.key === agentKey)
  if (!agent) return

  try {
    const res = await createSession(agent.agentType, '新对话')
    const sessionId = res.data.sessionId
    currentSessionId.value = sessionId

    // 通知父组件加载新会话
    emit('session-selected', { sessionId, agentKey })

    // 导航到对应页面
    router.push({ path: `/chat/${agentKey}`, query: { session: sessionId } })

    // 刷新会话列表
    await loadSessions()
  } catch (e) {
    console.error('Failed to create session:', e)
    // 降级：直接导航
    router.push(`/chat/${agentKey}`)
  }
}

// 点击会话项
const selectSession = (session) => {
  currentSessionId.value = session.session_id
  // 找到对应的 agentKey
  const agent = agents.find(a => a.agentType === session.agent_type)
  const agentKey = agent ? agent.key : 'smart-assistant'

  emit('session-selected', { sessionId: session.session_id, agentKey })
  router.push({ path: `/chat/${agentKey}`, query: { session: session.session_id } })
}

// 右键菜单
const handleContextMenu = (e, session) => {
  e.preventDefault()
  contextMenu.value = {
    visible: true,
    x: e.clientX,
    y: e.clientY,
    session,
  }
}

// 关闭右键菜单
const closeContextMenu = () => {
  contextMenu.value.visible = false
}

// 重命名会话
const startRename = (session) => {
  closeContextMenu()
  renamingSessionId.value = session.session_id
  renamingTitle.value = session.title || ''
}

// 确认重命名
const confirmRename = async () => {
  if (!renamingSessionId.value || !renamingTitle.value.trim()) return
  try {
    await updateSessionTitle(renamingSessionId.value, renamingTitle.value.trim())
    await loadSessions()
  } catch (e) {
    console.error('Failed to rename session:', e)
  }
  renamingSessionId.value = ''
  renamingTitle.value = ''
}

// 取消重命名
const cancelRename = () => {
  renamingSessionId.value = ''
  renamingTitle.value = ''
}

// 删除会话
const handleDeleteSession = async (session) => {
  closeContextMenu()
  if (!confirm('确定删除该会话吗？')) return
  try {
    await deleteSession(session.session_id)
    // 如果删除的是当前会话，清空选中并导航离开
    if (currentSessionId.value === session.session_id) {
      currentSessionId.value = ''
      // 导航到当前 agent 页面但不带 session 参数，让 ChatView 清空聊天区
      router.replace({ path: `/chat/${route.params.agentType || 'smart-assistant'}`, query: {} })
    }
    await loadSessions()
  } catch (e) {
    console.error('Failed to delete session:', e)
  }
}

const navigateTo = (path) => {
  router.push(path)
}

// 点击空白处关闭右键菜单
const handleGlobalClick = () => {
  closeContextMenu()
}

// 监听 ChatView 发出的 session-updated 事件，刷新侧边栏
const handleSessionUpdated = () => {
  loadSessions()
}

// 监听路由变化，同步 sessionId
watch(() => route.query.session, (newSessionId) => {
  if (newSessionId) {
    currentSessionId.value = newSessionId
  }
}, { immediate: true })

onMounted(() => {
  loadSessions()
  document.addEventListener('click', handleGlobalClick)
  window.addEventListener('session-updated', handleSessionUpdated)
})

onUnmounted(() => {
  document.removeEventListener('click', handleGlobalClick)
  window.removeEventListener('session-updated', handleSessionUpdated)
})

// 暴露刷新方法给父组件
defineExpose({ loadSessions })
</script>

<template>
  <aside class="sidebar" :class="{ 'sidebar--collapsed': collapsed, 'sidebar--mobile': mobile }" @click="handleGlobalClick">
    <!-- 品牌区 -->
    <div class="sidebar__brand" @click="navigateTo('/')">
      <span class="sidebar__logo">✦</span>
      <span v-if="!collapsed" class="sidebar__title">星云 AI</span>
      <button
        class="sidebar__toggle"
        :title="collapsed ? '展开侧边栏' : '收起侧边栏'"
        @click.stop="emit('toggle')"
      >
        <span class="toggle-icon">{{ collapsed ? '»' : '«' }}</span>
      </button>
    </div>

    <!-- 新建对话 -->
    <div v-if="!collapsed" class="sidebar__section">
      <button class="sidebar__new-chat" @click="startNewChat(currentAgent || 'smart-assistant')">
        <span class="new-chat-icon">+</span>
        <span>新建对话</span>
      </button>
    </div>

    <!-- 智能助手入口（默认选中） -->
    <div class="sidebar__section">
      <ul class="sidebar__agent-list">
        <li
          class="sidebar__agent-item sidebar__agent-item--primary"
          :class="{ 'sidebar__agent-item--active': currentAgent === smartAssistant.key }"
          :title="collapsed ? smartAssistant.label : ''"
          @click="startNewChat(smartAssistant.key)"
        >
          <span
            class="agent-icon agent-icon--primary"
            :style="{
              color: smartAssistant.color,
              backgroundColor: smartAssistant.bgColor,
            }"
          >
            {{ smartAssistant.icon }}
          </span>
          <span v-if="!collapsed" class="agent-label agent-label--primary">{{ smartAssistant.label }}</span>
        </li>
      </ul>
    </div>

    <!-- 专家直通（折叠分组） -->
    <div class="sidebar__section">
      <div
        v-if="!collapsed"
        class="sidebar__section-title sidebar__section-title--toggle"
        @click="expertsExpanded = !expertsExpanded"
      >
        <span>专家直通</span>
        <span class="toggle-arrow" :class="{ 'toggle-arrow--expanded': expertsExpanded }">›</span>
      </div>
      <ul v-if="expertsExpanded || collapsed" class="sidebar__agent-list">
        <li
          v-for="expert in experts"
          :key="expert.key"
          class="sidebar__agent-item"
          :class="{ 'sidebar__agent-item--active': currentAgent === expert.key }"
          :title="collapsed ? expert.label : ''"
          @click="startNewChat(expert.key)"
        >
          <span
            class="agent-icon agent-icon--small"
            :style="{
              color: expert.color,
              backgroundColor: expert.bgColor,
            }"
          >
            {{ expert.icon }}
          </span>
          <span v-if="!collapsed" class="agent-label">{{ expert.label }}</span>
        </li>
      </ul>
    </div>

    <!-- 会话历史（按当前 agentType 分组展示） -->
    <div v-if="!collapsed" class="sidebar__section sidebar__section--grow">
      <div class="sidebar__section-title">最近对话</div>
      <ul class="sidebar__history-list">
        <li
          v-for="chat in currentAgentSessions"
          :key="chat.session_id"
          class="sidebar__history-item"
          :class="{ 'sidebar__history-item--active': currentSessionId === chat.session_id }"
          @click="selectSession(chat)"
          @contextmenu="handleContextMenu($event, chat)"
          @mouseenter="hoveredSessionId = chat.session_id"
          @mouseleave="hoveredSessionId = ''"
        >
          <!-- 重命名模式 -->
          <div v-if="renamingSessionId === chat.session_id" class="rename-input-wrap">
            <input
              v-model="renamingTitle"
              class="rename-input"
              @keyup.enter="confirmRename"
              @keyup.escape="cancelRename"
              @blur="confirmRename"
              autofocus
            />
          </div>
          <!-- 普通模式 -->
          <template v-else>
            <div class="history-item__header">
              <span class="history-title truncate">{{ getDisplayTitle(chat) }}</span>
              <!-- hover 操作按钮 -->
              <div
                v-if="hoveredSessionId === chat.session_id"
                class="history-item__actions"
              >
                <button
                  class="history-action-btn"
                  title="重命名"
                  @click.stop="startRename(chat)"
                >
                  ✎
                </button>
                <button
                  class="history-action-btn history-action-btn--danger"
                  title="删除"
                  @click.stop="handleDeleteSession(chat)"
                >
                  ✕
                </button>
              </div>
            </div>
            <span class="history-time">{{ formatTime(chat.updated_at || chat.created_at) }}</span>
          </template>
        </li>
      </ul>
      <!-- 空状态 -->
      <div v-if="currentAgentSessions.length === 0" class="sidebar__empty">
        暂无对话记录
      </div>
    </div>

    <!-- 右键菜单 -->
    <Teleport to="body">
      <div
        v-if="contextMenu.visible"
        class="context-menu"
        :style="{ left: contextMenu.x + 'px', top: contextMenu.y + 'px' }"
        @click.stop
      >
        <div class="context-menu__item" @click="startRename(contextMenu.session)">
          <span class="context-menu__icon">✎</span>
          <span>重命名</span>
        </div>
        <div class="context-menu__item context-menu__item--danger" @click="handleDeleteSession(contextMenu.session)">
          <span class="context-menu__icon">✕</span>
          <span>删除</span>
        </div>
      </div>
    </Teleport>

    <!-- 底部 -->
    <div class="sidebar__footer">
      <div
        v-if="collapsed"
        class="sidebar__footer-item"
        title="展开侧边栏"
        @click="emit('toggle')"
      >
        <span class="footer-icon">»</span>
      </div>
      <div
        class="sidebar__footer-item"
        :class="{ 'sidebar__footer-item--active': isHome }"
        :title="collapsed ? '首页' : ''"
        @click="navigateTo('/')"
      >
        <span class="footer-icon">⌂</span>
        <span v-if="!collapsed">首页</span>
      </div>
      <div
        class="sidebar__footer-item"
        :class="{ 'sidebar__footer-item--active': isSettings }"
        :title="collapsed ? '设置' : ''"
        @click="navigateTo('/settings')"
      >
        <span class="footer-icon">⚙</span>
        <span v-if="!collapsed">设置</span>
      </div>
    </div>
  </aside>
</template>

<script>
// 格式化时间辅助函数
export function formatTime(dateStr) {
  if (!dateStr) return ''
  const date = new Date(dateStr)
  const now = new Date()
  const diff = now - date
  const minutes = Math.floor(diff / 60000)
  if (minutes < 1) return '刚刚'
  if (minutes < 60) return `${minutes}分钟前`
  const hours = Math.floor(minutes / 60)
  if (hours < 24) return `${hours}小时前`
  const days = Math.floor(hours / 24)
  if (days < 7) return `${days}天前`
  return `${date.getMonth() + 1}/${date.getDate()}`
}
</script>

<style scoped>
.sidebar {
  position: fixed;
  top: 0;
  left: 0;
  z-index: 100;
  width: var(--sidebar-width);
  height: 100vh;
  background: var(--color-bg-sidebar);
  border-right: 1px solid var(--color-border-light);
  display: flex;
  flex-direction: column;
  transition: width var(--duration-normal) var(--ease-default);
  overflow: hidden;
}

.sidebar--collapsed {
  width: var(--sidebar-collapsed-width);
}

/* ── 品牌区 ── */
.sidebar__brand {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-4);
  height: var(--header-height);
  cursor: pointer;
  user-select: none;
  border-bottom: 1px solid var(--color-border-light);
}

.sidebar__logo {
  font-size: var(--text-xl);
  color: var(--color-primary);
  flex-shrink: 0;
  width: 28px;
  text-align: center;
}

.sidebar__title {
  font-size: var(--text-md);
  font-weight: var(--font-semibold);
  color: var(--color-text-primary);
  white-space: nowrap;
}

.sidebar__toggle {
  margin-left: auto;
  width: 24px;
  height: 24px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: var(--radius-sm);
  color: var(--color-text-tertiary);
  transition: all var(--duration-fast) var(--ease-default);
  flex-shrink: 0;
}

.sidebar__toggle:hover {
  background: var(--color-bg-hover);
  color: var(--color-text-secondary);
}

.toggle-icon {
  font-size: var(--text-sm);
  font-weight: var(--font-semibold);
}

/* ── 新建对话 ── */
.sidebar__section {
  padding: var(--space-3) var(--space-3);
}

.sidebar__new-chat {
  width: 100%;
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-lg);
  font-size: var(--text-sm);
  color: var(--color-text-secondary);
  background: var(--color-bg-surface);
  border: 1px dashed var(--color-border);
  transition: all var(--duration-fast) var(--ease-default);
  cursor: pointer;
}

.sidebar__new-chat:hover {
  border-color: var(--color-primary);
  color: var(--color-primary);
  background: var(--color-primary-bg);
}

.new-chat-icon {
  font-size: var(--text-lg);
  font-weight: var(--font-normal);
  line-height: 1;
}

/* ── 智能体列表 ── */
.sidebar__section-title {
  font-size: var(--text-xs);
  font-weight: var(--font-medium);
  color: var(--color-text-tertiary);
  text-transform: uppercase;
  letter-spacing: 0.05em;
  padding: var(--space-1) var(--space-3);
  margin-bottom: var(--space-1);
}

.sidebar__agent-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-half);
}

/* ── 智能助手（主入口） ── */
.sidebar__agent-item--primary {
  padding: var(--space-3) var(--space-3);
  border-radius: var(--radius-lg);
  background: var(--color-primary-bg, rgba(99, 102, 241, 0.06));
  border: 1px solid var(--color-primary-bg, rgba(99, 102, 241, 0.12));
}

.sidebar__agent-item--primary:hover {
  background: var(--color-primary-bg, rgba(99, 102, 241, 0.12));
}

.sidebar__agent-item--primary.sidebar__agent-item--active {
  background: var(--color-primary-bg, rgba(99, 102, 241, 0.18));
  border-color: var(--color-primary, #6366f1);
}

.agent-icon--primary {
  width: 36px;
  height: 36px;
  font-size: var(--text-lg);
}

.agent-label--primary {
  font-size: var(--text-md);
  font-weight: var(--font-semibold);
}

/* ── 专家直通折叠分组 ── */
.sidebar__section-title--toggle {
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: space-between;
  user-select: none;
}

.sidebar__section-title--toggle:hover {
  color: var(--color-text-secondary);
}

.toggle-arrow {
  font-size: var(--text-sm);
  transition: transform var(--duration-fast) var(--ease-default);
}

.toggle-arrow--expanded {
  transform: rotate(90deg);
}

.agent-icon--small {
  width: 26px;
  height: 26px;
  font-size: var(--text-sm);
}

.sidebar__agent-item {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-lg);
  cursor: pointer;
  transition: all var(--duration-fast) var(--ease-default);
  white-space: nowrap;
}

.sidebar__agent-item:hover {
  background: var(--color-bg-hover);
}

.sidebar__agent-item--active {
  background: var(--color-bg-selected);
}

.agent-icon {
  width: 32px;
  height: 32px;
  border-radius: var(--radius-md);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: var(--text-md);
  flex-shrink: 0;
}

.agent-label {
  font-size: var(--text-sm);
  color: var(--color-text-primary);
  font-weight: var(--font-medium);
}

/* ── 会话历史 ── */
.sidebar__section--grow {
  flex: 1;
  overflow-y: auto;
  min-height: 0;
}

.sidebar__history-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-half);
}

.sidebar__history-item {
  display: flex;
  flex-direction: column;
  gap: var(--space-half);
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-md);
  cursor: pointer;
  transition: all var(--duration-fast) var(--ease-default);
  position: relative;
}

.sidebar__history-item:hover {
  background: var(--color-bg-hover);
}

.sidebar__history-item--active {
  background: var(--color-bg-selected);
}

.history-item__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.history-title {
  font-size: var(--text-sm);
  color: var(--color-text-primary);
  line-height: var(--leading-tight);
  flex: 1;
  min-width: 0;
}

/* hover 操作按钮 */
.history-item__actions {
  display: flex;
  gap: 2px;
  flex-shrink: 0;
}

.history-action-btn {
  width: 22px;
  height: 22px;
  border-radius: var(--radius-sm);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 11px;
  color: var(--color-text-tertiary);
  background: transparent;
  border: none;
  cursor: pointer;
  transition: all var(--duration-fast) var(--ease-default);
  opacity: 0.8;
}

.history-action-btn:hover {
  background: var(--color-bg-active, #f3f4f6);
  color: var(--color-text-secondary);
  opacity: 1;
}

.history-action-btn--danger:hover {
  background: rgba(231, 76, 60, 0.08);
  color: var(--color-danger, #e74c3c);
}

.history-time {
  font-size: var(--text-xs);
  color: var(--color-text-tertiary);
}

/* ── 重命名输入 ── */
.rename-input-wrap {
  width: 100%;
}

.rename-input {
  width: 100%;
  padding: 2px 6px;
  border: 1px solid var(--color-primary);
  border-radius: var(--radius-sm);
  font-size: var(--text-sm);
  background: var(--color-bg-surface);
  color: var(--color-text-primary);
  outline: none;
}

/* ── 空状态 ── */
.sidebar__empty {
  text-align: center;
  padding: var(--space-6) var(--space-3);
  font-size: var(--text-sm);
  color: var(--color-text-tertiary);
}

/* ── 右键菜单 ── */
.context-menu {
  position: fixed;
  z-index: 1000;
  min-width: 140px;
  background: var(--color-bg-surface);
  border: 1px solid var(--color-border-light);
  border-radius: var(--radius-lg);
  box-shadow: 0 4px 16px rgba(0, 0, 0, 0.12);
  padding: var(--space-1) 0;
  overflow: hidden;
}

.context-menu__item {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  font-size: var(--text-sm);
  color: var(--color-text-primary);
  cursor: pointer;
  transition: background var(--duration-fast) var(--ease-default);
}

.context-menu__item:hover {
  background: var(--color-bg-hover);
}

.context-menu__item--danger {
  color: var(--color-danger, #e74c3c);
}

.context-menu__item--danger:hover {
  background: rgba(231, 76, 60, 0.08);
}

.context-menu__icon {
  width: 20px;
  text-align: center;
  font-size: var(--text-sm);
}

/* ── 底部 ── */
.sidebar__footer {
  margin-top: auto;
  padding: var(--space-3);
  border-top: 1px solid var(--color-border-light);
  display: flex;
  flex-direction: column;
  gap: var(--space-half);
}

.sidebar__footer-item {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-md);
  cursor: pointer;
  font-size: var(--text-sm);
  color: var(--color-text-secondary);
  transition: all var(--duration-fast) var(--ease-default);
  white-space: nowrap;
}

.sidebar__footer-item:hover {
  background: var(--color-bg-hover);
  color: var(--color-text-primary);
}

.sidebar__footer-item--active {
  background: var(--color-bg-selected);
  color: var(--color-primary);
}

.footer-icon {
  width: 24px;
  text-align: center;
  font-size: var(--text-md);
  flex-shrink: 0;
}

/* ── 折叠态 ── */
.sidebar--collapsed .sidebar__brand {
  justify-content: center;
  padding: var(--space-4) var(--space-2);
}

.sidebar--collapsed .sidebar__toggle {
  display: none;
}

.sidebar--collapsed .sidebar__section {
  padding: var(--space-2);
}

.sidebar--collapsed .sidebar__agent-item {
  justify-content: center;
  padding: var(--space-2);
}

.sidebar--collapsed .sidebar__footer-item {
  justify-content: center;
  padding: var(--space-2);
}

/* ── 移动端 ── */
.sidebar--mobile {
  z-index: 110;
}

.sidebar--mobile.sidebar--collapsed {
  transform: translateX(-100%);
  width: var(--sidebar-width);
}

@media (max-width: 768px) {
  .sidebar {
    width: var(--sidebar-width);
  }
}
</style>
