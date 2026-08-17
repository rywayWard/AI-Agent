<!-- 【新增】src/views/SettingsView.vue -->
<!-- Notion/LifeOS 风格设置页：主题切换 + API 配置 + 关于 -->
<script setup>
import { ref, computed, onMounted } from 'vue'

const currentTheme = ref('light')

// 主题切换
const toggleTheme = (theme) => {
  currentTheme.value = theme
  document.documentElement.setAttribute('data-theme', theme)
  localStorage.setItem('theme', theme)
}

const themeOptions = [
  { value: 'light', label: '浅色' },
  { value: 'dark', label: '深色' },
]

// API 配置
const apiBaseUrl = ref('http://localhost:8123/api')
const defaultModel = ref('qwen-plus')

// 保存设置
const saveSettings = () => {
  localStorage.setItem('apiBaseUrl', apiBaseUrl.value)
  localStorage.setItem('defaultModel', defaultModel.value)
  showSaveSuccess.value = true
  setTimeout(() => {
    showSaveSuccess.value = false
  }, 2000)
}

const showSaveSuccess = ref(false)

// 初始化
onMounted(() => {
  const saved = localStorage.getItem('theme')
  if (saved) {
    currentTheme.value = saved
    document.documentElement.setAttribute('data-theme', saved)
  }
  const savedUrl = localStorage.getItem('apiBaseUrl')
  if (savedUrl) apiBaseUrl.value = savedUrl
  const savedModel = localStorage.getItem('defaultModel')
  if (savedModel) defaultModel.value = savedModel
})
</script>

<template>
  <div class="settings">
    <div class="settings__inner">
      <h1 class="settings__title">设置</h1>

      <!-- 外观 -->
      <section class="settings__section">
        <h2 class="section-title">外观</h2>
        <div class="setting-item">
          <div class="setting-item__info">
            <span class="setting-label">主题</span>
            <span class="setting-desc">选择界面主题风格</span>
          </div>
          <div class="theme-switcher">
            <button
              v-for="opt in themeOptions"
              :key="opt.value"
              class="theme-btn"
              :class="{ 'theme-btn--active': currentTheme === opt.value }"
              @click="toggleTheme(opt.value)"
            >
              {{ opt.label }}
            </button>
          </div>
        </div>
      </section>

      <!-- 接口配置 -->
      <section class="settings__section">
        <h2 class="section-title">接口配置</h2>
        <div class="setting-item setting-item--vertical">
          <div class="setting-item__info">
            <span class="setting-label">API 地址</span>
            <span class="setting-desc">后端服务地址</span>
          </div>
          <input
            v-model="apiBaseUrl"
            type="text"
            class="setting-input"
            placeholder="http://localhost:8123/api"
          />
        </div>
        <div class="setting-item setting-item--vertical">
          <div class="setting-item__info">
            <span class="setting-label">默认模型</span>
            <span class="setting-desc">对话使用的默认模型名称</span>
          </div>
          <input
            v-model="defaultModel"
            type="text"
            class="setting-input"
            placeholder="qwen-plus"
          />
        </div>
      </section>

      <!-- 关于 -->
      <section class="settings__section">
        <h2 class="section-title">关于</h2>
        <div class="setting-item">
          <div class="setting-item__info">
            <span class="setting-label">版本</span>
            <span class="setting-desc">星云 AI v0.1.0</span>
          </div>
        </div>
        <div class="setting-item">
          <div class="setting-item__info">
            <span class="setting-label">技术栈</span>
            <span class="setting-desc">Vue 3 · Spring AI · PGVector · MCP</span>
          </div>
        </div>
      </section>

      <!-- 保存按钮 -->
      <div class="settings__actions">
        <button class="save-btn" @click="saveSettings">
          保存设置
        </button>
        <transition name="fade">
          <span v-if="showSaveSuccess" class="save-success">已保存</span>
        </transition>
      </div>
    </div>
  </div>
</template>

<style scoped>
.settings {
  flex: 1;
  overflow-y: auto;
  padding: var(--space-8) var(--space-6);
}

.settings__inner {
  max-width: 640px;
  margin: 0 auto;
}

.settings__title {
  font-size: var(--text-2xl);
  font-weight: var(--font-semibold);
  color: var(--color-text-primary);
  margin-bottom: var(--space-8);
}

/* ── 区块 ── */
.settings__section {
  margin-bottom: var(--space-8);
}

.section-title {
  font-size: var(--text-xs);
  font-weight: var(--font-medium);
  color: var(--color-text-tertiary);
  text-transform: uppercase;
  letter-spacing: 0.05em;
  margin-bottom: var(--space-4);
  padding-bottom: var(--space-2);
  border-bottom: 1px solid var(--color-border-light);
}

/* ── 设置项 ── */
.setting-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: var(--space-4) 0;
  border-bottom: 1px solid var(--color-border-light);
}

.setting-item--vertical {
  flex-direction: column;
  align-items: flex-start;
  gap: var(--space-3);
}

.setting-item__info {
  display: flex;
  flex-direction: column;
  gap: var(--space-half);
}

.setting-label {
  font-size: var(--text-base);
  font-weight: var(--font-medium);
  color: var(--color-text-primary);
}

.setting-desc {
  font-size: var(--text-xs);
  color: var(--color-text-tertiary);
}

/* ── 主题切换 ── */
.theme-switcher {
  display: flex;
  gap: var(--space-1);
  background: var(--color-bg-hover);
  border-radius: var(--radius-md);
  padding: var(--space-half);
}

.theme-btn {
  padding: var(--space-1) var(--space-4);
  border-radius: var(--radius-sm);
  font-size: var(--text-sm);
  color: var(--color-text-secondary);
  transition: all var(--duration-fast) var(--ease-default);
}

.theme-btn--active {
  background: var(--color-bg-surface);
  color: var(--color-text-primary);
  box-shadow: var(--shadow-xs);
  font-weight: var(--font-medium);
}

.theme-btn:hover:not(.theme-btn--active) {
  color: var(--color-text-primary);
}

/* ── 输入框 ── */
.setting-input {
  width: 100%;
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-input);
  color: var(--color-text-primary);
  font-size: var(--text-sm);
  transition: all var(--duration-fast) var(--ease-default);
}

.setting-input:focus {
  border-color: var(--color-border-focus);
  box-shadow: 0 0 0 3px var(--color-primary-bg);
}

.setting-input::placeholder {
  color: var(--color-text-disabled);
}

/* ── 保存 ── */
.settings__actions {
  display: flex;
  align-items: center;
  gap: var(--space-4);
  padding-top: var(--space-6);
}

.save-btn {
  padding: var(--space-2) var(--space-6);
  border-radius: var(--radius-lg);
  background: var(--color-primary);
  color: var(--color-text-inverse);
  font-size: var(--text-sm);
  font-weight: var(--font-medium);
  transition: all var(--duration-fast) var(--ease-default);
}

.save-btn:hover {
  background: var(--color-primary-dark);
}

.save-success {
  font-size: var(--text-sm);
  color: var(--color-success);
  font-weight: var(--font-medium);
}

/* ── 过渡 ── */
.fade-enter-active,
.fade-leave-active {
  transition: opacity var(--duration-normal) var(--ease-default);
}

.fade-enter-from,
.fade-leave-to {
  opacity: 0;
}
</style>
