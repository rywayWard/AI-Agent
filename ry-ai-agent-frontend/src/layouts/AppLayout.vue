<!-- Notion/LifeOS 风格布局外壳：左侧可折叠侧边栏 + 中央主内容区 + 移动端遮罩 + 右上角用户菜单（纯 HTML/CSS，无 UI 库依赖） -->
<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import Sidebar from '@/components/Sidebar.vue'
import { getUserId, clearAuth } from '@/utils/auth'

const router = useRouter()
const sidebarCollapsed = ref(false)
const isMobile = ref(false)
const showUserMenu = ref(false)

const currentUserId = computed(() => getUserId() || '未知用户')

const toggleSidebar = () => {
  sidebarCollapsed.value = !sidebarCollapsed.value
}

const sidebarWidth = computed(() => {
  if (isMobile.value) return '0px'
  return sidebarCollapsed.value ? 'var(--sidebar-collapsed-width)' : 'var(--sidebar-width)'
})

const showOverlay = computed(() => isMobile.value && !sidebarCollapsed.value)

const handleOverlayClick = () => {
  sidebarCollapsed.value = true
}

const checkMobile = () => {
  const wasMobile = isMobile.value
  isMobile.value = window.innerWidth < 768
  if (isMobile.value && !wasMobile) {
    sidebarCollapsed.value = true
  }
  if (!isMobile.value && wasMobile) {
    sidebarCollapsed.value = false
  }
}

const toggleUserMenu = (e) => {
  e.stopPropagation()
  showUserMenu.value = !showUserMenu.value
}

const closeUserMenu = () => {
  showUserMenu.value = false
}

const handleLogout = () => {
  if (window.confirm('确定要退出登录吗？')) {
    clearAuth()
    showUserMenu.value = false
    router.replace({ name: 'login' })
  }
}

onMounted(() => {
  checkMobile()
  window.addEventListener('resize', checkMobile)
  document.addEventListener('click', closeUserMenu)
})

onUnmounted(() => {
  window.removeEventListener('resize', checkMobile)
  document.removeEventListener('click', closeUserMenu)
})
</script>

<template>
  <div class="app-layout">
    <Sidebar
      :collapsed="sidebarCollapsed"
      :mobile="isMobile"
      @toggle="toggleSidebar"
    />
    <transition name="fade">
      <div
        v-if="showOverlay"
        class="sidebar-overlay"
        @click="handleOverlayClick"
      />
    </transition>
    <main
      class="app-main"
      :style="{ marginLeft: sidebarWidth }"
    >
      <router-view />
    </main>

    <!-- 右上角用户菜单 -->
    <div class="user-menu">
      <button class="user-trigger" @click="toggleUserMenu">
        <span class="user-avatar">{{ currentUserId.charAt(0).toUpperCase() }}</span>
        <span class="user-name">{{ currentUserId }}</span>
        <span class="user-arrow">▾</span>
      </button>
      <transition name="dropdown">
        <div v-if="showUserMenu" class="user-dropdown">
          <div class="user-dropdown-item user-dropdown-header">
            <span class="user-dropdown-label">当前用户</span>
            <span class="user-dropdown-value">{{ currentUserId }}</span>
          </div>
          <div class="user-dropdown-divider"></div>
          <button class="user-dropdown-item user-dropdown-action" @click="handleLogout">
            <span class="user-dropdown-icon">⏻</span>
            <span>退出登录</span>
          </button>
        </div>
      </transition>
    </div>
  </div>
</template>

<style scoped>
.app-layout {
  width: 100%;
  height: 100%;
  background: var(--color-bg-page);
}

.app-main {
  height: 100%;
  transition: margin-left var(--duration-normal) var(--ease-default);
  display: flex;
  flex-direction: column;
}

.sidebar-overlay {
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
  z-index: 90;
  background: rgba(0, 0, 0, 0.4);
}

/* 用户菜单 */
.user-menu {
  position: fixed;
  top: 12px;
  right: 20px;
  z-index: 100;
}

.user-trigger {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 4px 12px 4px 4px;
  border-radius: 20px;
  cursor: pointer;
  background: rgba(255, 255, 255, 0.92);
  backdrop-filter: blur(8px);
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.06);
  border: 1px solid rgba(0, 0, 0, 0.04);
  transition: all 0.2s;
  font-family: inherit;
}

.user-trigger:hover {
  background: #ffffff;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.1);
}

.user-avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  border-radius: 50%;
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
  color: #fff;
  font-weight: 600;
  font-size: 14px;
}

.user-name {
  font-size: 13px;
  color: #333;
  font-weight: 500;
}

.user-arrow {
  font-size: 10px;
  color: #999;
}

.user-dropdown {
  position: absolute;
  top: calc(100% + 8px);
  right: 0;
  min-width: 200px;
  background: #ffffff;
  border-radius: 8px;
  box-shadow: 0 4px 16px rgba(0, 0, 0, 0.1);
  border: 1px solid rgba(0, 0, 0, 0.06);
  overflow: hidden;
}

.user-dropdown-item {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  padding: 10px 14px;
  font-size: 13px;
  color: #333;
  text-align: left;
  background: none;
  border: none;
  cursor: pointer;
  font-family: inherit;
  box-sizing: border-box;
}

.user-dropdown-header {
  cursor: default;
  background: #fafbfc;
}

.user-dropdown-action:hover {
  background: #f5f7fa;
}

.user-dropdown-action:active {
  background: #ebeef3;
}

.user-dropdown-label {
  color: #999;
  font-size: 12px;
  margin-right: 4px;
}

.user-dropdown-value {
  color: #333;
  font-weight: 500;
}

.user-dropdown-icon {
  display: inline-block;
  width: 16px;
  text-align: center;
  color: #667eea;
}

.user-dropdown-divider {
  height: 1px;
  background: rgba(0, 0, 0, 0.04);
}

/* 过渡动画 */
.fade-enter-active,
.fade-leave-active {
  transition: opacity var(--duration-normal) var(--ease-default);
}

.fade-enter-from,
.fade-leave-to {
  opacity: 0;
}

.dropdown-enter-active,
.dropdown-leave-active {
  transition: all 0.18s ease;
}

.dropdown-enter-from,
.dropdown-leave-to {
  opacity: 0;
  transform: translateY(-6px);
}

@media (max-width: 768px) {
  .app-main {
    margin-left: 0 !important;
  }
  .user-name {
    display: none;
  }
  .user-menu {
    right: 12px;
  }
}
</style>
