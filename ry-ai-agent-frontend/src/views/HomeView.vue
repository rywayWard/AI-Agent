<!-- 【新增】src/views/HomeView.vue -->
<!-- Notion/LifeOS 风格首页：欢迎语 + 智能体卡片网格 + 快速输入 -->
<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'

const router = useRouter()
const quickInput = ref('')

const agents = [
  {
    key: 'love-master',
    label: '恋爱大师',
    desc: '情感咨询、沟通技巧、关系维护',
    icon: '♡',
    color: 'var(--agent-love)',
    bgColor: 'var(--agent-love-bg)',
    cardBg: 'var(--agent-love-bg)',
  },
  {
    key: 'code-craftsman',
    label: '代码工匠',
    desc: '代码生成、重构建议、Bug 诊断',
    icon: '⚙',
    color: 'var(--agent-code)',
    bgColor: 'var(--agent-code-bg)',
    cardBg: 'var(--agent-code-bg)',
  },
  {
    key: 'scholar',
    label: '学术研究员',
    desc: '论文检索、文献综述、研究方案',
    icon: '◈',
    color: 'var(--agent-scholar)',
    bgColor: 'var(--agent-scholar-bg)',
    cardBg: 'var(--agent-scholar-bg)',
  },
  {
    key: 'super-agent',
    label: '超级智能体',
    desc: '多步推理、工具调用、复杂任务',
    icon: '✦',
    color: 'var(--agent-super)',
    bgColor: 'var(--agent-super-bg)',
    cardBg: 'var(--agent-super-bg)',
  },
]

const handleCardClick = (agentKey) => {
  router.push(`/chat/${agentKey}`)
}

const handleQuickSubmit = () => {
  if (!quickInput.value.trim()) return
  // 默认跳转到超级智能体
  router.push({ path: '/chat/super-agent', query: { q: quickInput.value.trim() } })
  quickInput.value = ''
}
</script>

<template>
  <div class="home">
    <!-- 欢迎区 -->
    <div class="home__hero">
      <h1 class="home__title">
        你好，有什么可以帮你的？
      </h1>
      <p class="home__subtitle">
        选择一个智能体开始对话，或直接在下方输入问题
      </p>
    </div>

    <!-- 快速输入 -->
    <div class="home__quick-input">
      <div class="quick-input-wrapper">
        <input
          v-model="quickInput"
          type="text"
          placeholder="输入你的问题，按 Enter 发送..."
          class="quick-input-field"
          @keydown.enter="handleQuickSubmit"
        />
        <button
          class="quick-input-btn"
          :disabled="!quickInput.trim()"
          @click="handleQuickSubmit"
        >
          <span class="btn-icon">→</span>
        </button>
      </div>
    </div>

    <!-- 智能体卡片 -->
    <div class="home__agents">
      <h2 class="home__agents-title">智能体</h2>
      <div class="agents-grid">
        <div
          v-for="agent in agents"
          :key="agent.key"
          class="agent-card"
          @click="handleCardClick(agent.key)"
        >
          <div class="agent-card__icon" :style="{ backgroundColor: agent.cardBg }">
            <span :style="{ color: agent.color }">{{ agent.icon }}</span>
          </div>
          <div class="agent-card__body">
            <div class="agent-card__name" :style="{ color: agent.color }">{{ agent.label }}</div>
            <div class="agent-card__desc">{{ agent.desc }}</div>
          </div>
          <div class="agent-card__arrow">
            <span>→</span>
          </div>
        </div>
      </div>
    </div>

    <!-- 提示区 -->
    <div class="home__tips">
      <span class="tip-text">提示：你可以随时通过左侧导航切换智能体</span>
    </div>
  </div>
</template>

<style scoped>
.home {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: var(--space-16) var(--space-6) var(--space-8);
  max-width: 800px;
  margin: 0 auto;
  width: 100%;
}

/* ── 欢迎区 ── */
.home__hero {
  text-align: center;
  margin-bottom: var(--space-8);
}

.home__title {
  font-size: var(--text-3xl);
  font-weight: var(--font-semibold);
  color: var(--color-text-primary);
  margin-bottom: var(--space-3);
  line-height: var(--leading-tight);
}

.home__subtitle {
  font-size: var(--text-md);
  color: var(--color-text-tertiary);
  line-height: var(--leading-relaxed);
}

/* ── 快速输入 ── */
.home__quick-input {
  width: 100%;
  margin-bottom: var(--space-10);
}

.quick-input-wrapper {
  display: flex;
  align-items: center;
  background: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  padding: var(--space-2) var(--space-2) var(--space-2) var(--space-4);
  box-shadow: var(--shadow-sm);
  transition: all var(--duration-fast) var(--ease-default);
}

.quick-input-wrapper:focus-within {
  border-color: var(--color-border-focus);
  box-shadow: var(--shadow-md), 0 0 0 3px var(--color-primary-bg);
}

.quick-input-field {
  flex: 1;
  border: none;
  background: transparent;
  font-size: var(--text-md);
  color: var(--color-text-primary);
  padding: var(--space-2) 0;
}

.quick-input-field::placeholder {
  color: var(--color-text-disabled);
}

.quick-input-btn {
  width: 36px;
  height: 36px;
  border-radius: var(--radius-md);
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--color-primary);
  color: var(--color-text-inverse);
  transition: all var(--duration-fast) var(--ease-default);
  flex-shrink: 0;
}

.quick-input-btn:hover:not(:disabled) {
  background: var(--color-primary-dark);
}

.quick-input-btn:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

.btn-icon {
  font-size: var(--text-lg);
  line-height: 1;
}

/* ── 智能体卡片 ── */
.home__agents {
  width: 100%;
  margin-bottom: var(--space-8);
}

.home__agents-title {
  font-size: var(--text-sm);
  font-weight: var(--font-medium);
  color: var(--color-text-tertiary);
  text-transform: uppercase;
  letter-spacing: 0.05em;
  margin-bottom: var(--space-4);
  padding-left: var(--space-1);
}

.agents-grid {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: var(--space-4);
}

.agent-card {
  display: flex;
  align-items: center;
  gap: var(--space-4);
  padding: var(--space-5);
  background: var(--color-bg-surface);
  border: 1px solid var(--color-border-light);
  border-radius: var(--radius-lg);
  cursor: pointer;
  transition: all var(--duration-fast) var(--ease-default);
}

.agent-card:hover {
  border-color: var(--color-border-hover);
  box-shadow: var(--shadow-md);
  transform: translateY(-1px);
}

.agent-card:active {
  transform: translateY(0);
}

.agent-card__icon {
  width: 48px;
  height: 48px;
  border-radius: var(--radius-lg);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: var(--text-xl);
  flex-shrink: 0;
}

.agent-card__body {
  flex: 1;
  min-width: 0;
}

.agent-card__name {
  font-size: var(--text-md);
  font-weight: var(--font-semibold);
  margin-bottom: var(--space-half);
}

.agent-card__desc {
  font-size: var(--text-xs);
  color: var(--color-text-tertiary);
  line-height: var(--leading-normal);
}

.agent-card__arrow {
  color: var(--color-text-disabled);
  font-size: var(--text-md);
  transition: all var(--duration-fast) var(--ease-default);
  flex-shrink: 0;
}

.agent-card:hover .agent-card__arrow {
  color: var(--color-primary);
  transform: translateX(2px);
}

/* ── 提示区 ── */
.home__tips {
  text-align: center;
}

.tip-text {
  font-size: var(--text-xs);
  color: var(--color-text-disabled);
}

/* ── 响应式 ── */
@media (max-width: 768px) {
  .home {
    padding: var(--space-10) var(--space-4) var(--space-6);
  }

  .home__title {
    font-size: var(--text-2xl);
  }

  .agents-grid {
    grid-template-columns: 1fr;
  }

  .agent-card {
    padding: var(--space-4);
  }
}
</style>
