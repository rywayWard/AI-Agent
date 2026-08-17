<!-- 【修改】src/layouts/AppLayout.vue -->
<!-- Notion/LifeOS 风格布局外壳：左侧可折叠侧边栏 + 中央主内容区 + 移动端遮罩 -->
<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { useRoute } from 'vue-router'
import Sidebar from '@/components/Sidebar.vue'

const route = useRoute()
const sidebarCollapsed = ref(false)
const isMobile = ref(false)

const toggleSidebar = () => {
  sidebarCollapsed.value = !sidebarCollapsed.value
}

const sidebarWidth = computed(() => {
  if (isMobile.value) return '0px'
  return sidebarCollapsed.value ? 'var(--sidebar-collapsed-width)' : 'var(--sidebar-width)'
})

// 移动端侧边栏遮罩
const showOverlay = computed(() => isMobile.value && !sidebarCollapsed.value)

const handleOverlayClick = () => {
  sidebarCollapsed.value = true
}

// 响应式检测
const checkMobile = () => {
  const wasMobile = isMobile.value
  isMobile.value = window.innerWidth < 768
  // 进入移动端时自动折叠
  if (isMobile.value && !wasMobile) {
    sidebarCollapsed.value = true
  }
  // 退出移动端时自动展开
  if (!isMobile.value && wasMobile) {
    sidebarCollapsed.value = false
  }
}

onMounted(() => {
  checkMobile()
  window.addEventListener('resize', checkMobile)
})

onUnmounted(() => {
  window.removeEventListener('resize', checkMobile)
})
</script>

<template>
  <div class="app-layout">
    <Sidebar
      :collapsed="sidebarCollapsed"
      :mobile="isMobile"
      @toggle="toggleSidebar"
    />
    <!-- 移动端遮罩 -->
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

.fade-enter-active,
.fade-leave-active {
  transition: opacity var(--duration-normal) var(--ease-default);
}

.fade-enter-from,
.fade-leave-to {
  opacity: 0;
}

@media (max-width: 768px) {
  .app-main {
    margin-left: 0 !important;
  }
}
</style>
