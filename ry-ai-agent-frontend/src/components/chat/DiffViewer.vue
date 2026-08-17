<!-- src/components/chat/DiffViewer.vue -->
<!-- 代码 diff 对比组件：side-by-side 模式，左侧原始（红），右侧修改（绿） -->
<script setup>
import { ref, computed, watch } from 'vue'
import { diffLines } from 'diff'

const props = defineProps({
  oldCode: { type: String, default: '' },
  newCode: { type: String, default: '' },
  fileName: { type: String, default: '' },
  /** 显示模式: 'split' 左右分栏, 'unified' 统一对比 */
  mode: { type: String, default: 'split' },
})

const currentMode = ref(props.mode)

// 计算 diff 结果（按行）
const diffResult = computed(() => {
  if (!props.oldCode && !props.newCode) return []
  return diffLines(props.oldCode || '', props.newCode || '')
})

// 构建左右两列数据
const splitRows = computed(() => {
  const rows = []
  diffResult.value.forEach(part => {
    const lines = part.value.split('\n')
    // 去掉末尾空行（diff 产生的额外换行）
    if (lines[lines.length - 1] === '') lines.pop()

    if (part.removed) {
      // 删除的行：左边显示，右边空
      lines.forEach(line => {
        rows.push({ left: { line, type: 'removed' }, right: { line: '', type: 'empty' } })
      })
    } else if (part.added) {
      // 新增的行：左边空，右边显示
      lines.forEach(line => {
        rows.push({ left: { line: '', type: 'empty' }, right: { line, type: 'added' } })
      })
    } else {
      // 未修改的行：两边都显示
      lines.forEach(line => {
        rows.push({ left: { line, type: 'normal' }, right: { line, type: 'normal' } })
      })
    }
  })
  return rows
})

// 统计
const stats = computed(() => {
  let additions = 0, deletions = 0
  splitRows.value.forEach(row => {
    if (row.left.type === 'removed') deletions++
    if (row.right.type === 'added') additions++
  })
  return { additions, deletions }
})

// 行号
const rowNumbers = computed(() => {
  let leftLine = 0, rightLine = 0
  return splitRows.value.map(row => {
    if (row.left.type !== 'empty') leftLine++
    if (row.right.type !== 'empty') rightLine++
    return {
      left: row.left.type === 'empty' ? '' : leftLine,
      right: row.right.type === 'empty' ? '' : rightLine,
    }
  })
})

const toggleMode = () => {
  currentMode.value = currentMode.value === 'split' ? 'unified' : 'split'
}
</script>

<template>
  <div class="diff-viewer">
    <!-- 头部 -->
    <div class="diff-viewer__header">
      <span class="diff-viewer__icon">🔄</span>
      <span class="diff-viewer__title">代码对比</span>
      <span v-if="fileName" class="diff-viewer__file">{{ fileName }}</span>
      <div class="diff-viewer__stats">
        <span class="stat stat--add">+{{ stats.additions }}</span>
        <span class="stat stat--del">-{{ stats.deletions }}</span>
      </div>
      <button class="diff-viewer__toggle" @click="toggleMode" :title="currentMode === 'split' ? '切换为统一对比' : '切换为分栏对比'">
        {{ currentMode === 'split' ? '⊟' : '⊞' }}
      </button>
    </div>

    <!-- Split 模式：左右分栏 -->
    <div v-if="currentMode === 'split'" class="diff-viewer__split">
      <!-- 表头 -->
      <div class="diff-split__head">
        <div class="diff-split__col diff-split__col--left">
          <span class="col-label">原代码</span>
        </div>
        <div class="diff-split__col diff-split__col--right">
          <span class="col-label">修改后</span>
        </div>
      </div>
      <!-- 内容 -->
      <div class="diff-viewer__body">
        <div v-for="(row, i) in splitRows" :key="i" class="diff-split__row">
          <div class="diff-split__col diff-split__col--left" :class="`diff-split__col--${row.left.type}`">
            <span class="line-num">{{ rowNumbers[i].left }}</span>
            <span class="line-content">{{ row.left.line || ' ' }}</span>
          </div>
          <div class="diff-split__col diff-split__col--right" :class="`diff-split__col--${row.right.type}`">
            <span class="line-num">{{ rowNumbers[i].right }}</span>
            <span class="line-content">{{ row.right.line || ' ' }}</span>
          </div>
        </div>
      </div>
    </div>

    <!-- Unified 模式 -->
    <div v-else class="diff-viewer__unified">
      <div class="diff-viewer__body">
        <div v-for="(row, i) in splitRows" :key="i" class="diff-unified__row" :class="{
          'diff-unified__row--added': row.right.type === 'added',
          'diff-unified__row--removed': row.left.type === 'removed',
          'diff-unified__row--normal': row.left.type === 'normal' && row.right.type === 'normal',
        }">
          <span class="line-prefix">
            {{ row.left.type === 'removed' ? '-' : row.right.type === 'added' ? '+' : ' ' }}
          </span>
          <span class="line-content">{{ row.left.type === 'removed' ? row.left.line : row.right.line || ' ' }}</span>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.diff-viewer {
  border: 1px solid var(--color-border-light);
  border-radius: var(--radius-md);
  overflow: hidden;
  margin: var(--space-3) 0;
  background: var(--color-bg-surface);
}

.diff-viewer__header {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  background: var(--color-bg-hover);
  border-bottom: 1px solid var(--color-border-light);
}

.diff-viewer__icon { font-size: var(--text-sm); }
.diff-viewer__title { font-size: var(--text-sm); font-weight: var(--font-medium); color: var(--color-text-primary); }
.diff-viewer__file {
  font-family: 'Courier New', 'Microsoft YaHei', '微软雅黑',
    'PingFang SC', 'Hiragino Sans GB', 'Source Han Sans CN',
    'Noto Sans CJK SC', monospace;
  font-size: var(--text-xs);
  color: var(--color-text-secondary);
  background: var(--color-bg-surface);
  padding: 2px 8px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--color-border-light);
}

.diff-viewer__stats { margin-left: auto; display: flex; gap: var(--space-2); }
.stat { font-size: var(--text-xs); font-weight: var(--font-medium); font-family: 'Courier New', 'Microsoft YaHei', '微软雅黑', 'PingFang SC', monospace; }
.stat--add { color: #16a34a; }
.stat--del { color: #dc2626; }

.diff-viewer__toggle {
  background: transparent;
  border: 1px solid var(--color-border-light);
  border-radius: var(--radius-sm);
  padding: 2px 8px;
  cursor: pointer;
  font-size: var(--text-sm);
  color: var(--color-text-secondary);
}
.diff-viewer__toggle:hover { background: var(--color-bg-active, #e5e7eb); }

.diff-viewer__body {
  max-height: 500px;
  overflow-y: auto;
  font-family: 'Courier New', 'Consolas', 'Monaco',
    'Microsoft YaHei', '微软雅黑', 'PingFang SC',
    'Hiragino Sans GB', 'Source Han Sans CN', 'Noto Sans CJK SC',
    monospace;
  font-size: var(--text-sm);
  line-height: 1.6;
}

/* ── Split 模式 ── */
.diff-viewer__split .diff-split__head {
  display: flex;
  background: var(--color-bg-hover);
  border-bottom: 1px solid var(--color-border-light);
  position: sticky;
  top: 0;
  z-index: 1;
}
.diff-split__col {
  flex: 1;
  display: flex;
  align-items: center;
  padding: 4px 8px;
  min-width: 0;
  font-size: var(--text-xs);
  color: var(--color-text-secondary);
  font-weight: var(--font-medium);
  white-space: pre;
}
.diff-split__col--left { border-right: 1px solid var(--color-border-light); }
.col-label { padding: 0 4px; }

.diff-split__row { display: flex; min-height: 22px; }
.diff-split__col--left { border-right: 1px solid var(--color-border-light); }

.line-num {
  display: inline-block;
  width: 32px;
  flex-shrink: 0;
  text-align: right;
  padding-right: 8px;
  color: var(--color-text-tertiary);
  user-select: none;
  font-size: var(--text-xs);
  opacity: 0.7;
}

.line-content {
  flex: 1;
  overflow-x: auto;
  white-space: pre;
  padding-right: 8px;
}

/* 颜色 */
.diff-split__col--removed {
  background: #fee2e2;
  color: #991b1b;
}
.diff-split__col--removed .line-content { color: #991b1b; }

.diff-split__col--added {
  background: #dcfce7;
  color: #166534;
}
.diff-split__col--added .line-content { color: #166534; }

.diff-split__col--normal {
  background: var(--color-bg-surface);
}
.diff-split__col--empty {
  background: #f9fafb;
  opacity: 0.4;
}

/* ── Unified 模式 ── */
.diff-unified__row { display: flex; padding: 0 8px; white-space: pre; }
.line-prefix {
  width: 16px;
  flex-shrink: 0;
  text-align: center;
  user-select: none;
  opacity: 0.7;
}
.diff-unified__row--added { background: #dcfce7; color: #166534; }
.diff-unified__row--added .line-prefix { color: #16a34a; }
.diff-unified__row--removed { background: #fee2e2; color: #991b1b; }
.diff-unified__row--removed .line-prefix { color: #dc2626; }
.diff-unified__row--normal { background: var(--color-bg-surface); }
</style>