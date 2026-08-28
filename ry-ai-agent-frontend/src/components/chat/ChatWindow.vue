<!-- src/components/chat/ChatWindow.vue -->
<!-- Notion/LifeOS 风格对话窗口：Markdown 渲染 + 代码高亮 + 思考过程可视化 -->
<!-- isJson=true（代码工匠/学术研究员）：解析 JSON 事件，分别渲染 thinking/tool_call/tool_result/step/answer/done/error -->
<!-- isJson=false（恋爱大师）：沿用旧逻辑，直接拼接纯文本，不解析 JSON -->
<script setup>
import { ref, watch, nextTick, onMounted } from 'vue'
import { marked } from 'marked'
import hljs from 'highlight.js/lib/core'
import python from 'highlight.js/lib/languages/python'
import javascript from 'highlight.js/lib/languages/javascript'
import java from 'highlight.js/lib/languages/java'
import typescript from 'highlight.js/lib/languages/typescript'
import xml from 'highlight.js/lib/languages/xml'
import bash from 'highlight.js/lib/languages/bash'
import json from 'highlight.js/lib/languages/json'
import sql from 'highlight.js/lib/languages/sql'
import 'highlight.js/styles/github.css'
import DiffViewer from './DiffViewer.vue'

// 注册常用语言
hljs.registerLanguage('python', python)
hljs.registerLanguage('javascript', javascript)
hljs.registerLanguage('typescript', typescript)
hljs.registerLanguage('java', java)
hljs.registerLanguage('xml', xml)
hljs.registerLanguage('html', xml)
hljs.registerLanguage('bash', bash)
hljs.registerLanguage('json', json)
hljs.registerLanguage('sql', sql)

// 配置 marked
marked.setOptions({
  highlight(code, lang) {
    if (lang && hljs.getLanguage(lang)) {
      try {
        return hljs.highlight(code, { language: lang }).value
      } catch (e) { /* fall through */ }
    }
    return hljs.highlightAuto(code).value
  },
  breaks: true,
  gfm: true,
})

const props = defineProps({
  messages: {
    type: Array,
    default: () => [],
  },
  agentConfig: {
    type: Object,
    default: () => ({}),
  },
  isStreaming: {
    type: Boolean,
    default: false,
  },
})

const scrollContainer = ref(null)
// 折叠面板状态：key = msg.id + panel-type，value = boolean
const collapsedPanels = ref({})
// 下载令牌（从 localStorage 获取，JWT 支持 ?token= 参数传递给下载链接）
const downloadToken = typeof window !== 'undefined' ? (localStorage.getItem('ry_ai_token') || '') : ''

// 工具名称中文映射（用于实时思考步骤）
const toolStepMap = {
  searchKnowledgeBase: { label: '检索本地知识库', icon: '🔍', color: '#6366f1' },
  searchPapers: { label: '搜索学术论文', icon: '🌐', color: '#3b82f6' },
  parsePDF: { label: '解析 PDF 文件', icon: '📄', color: '#8b5cf6' },
  generateReport: { label: '生成研究报告', icon: '📝', color: '#10b981' },
  readFile: { label: '读取文件', icon: '📂', color: '#f59e0b' },
  writeFile: { label: '写入文件', icon: '💾', color: '#06b6d4' },
  executeCode: { label: '执行代码', icon: '⚡', color: '#ef4444' },
  searchStackOverflow: { label: '搜索 Stack Overflow', icon: '🔍', color: '#f97316' },
  doTerminate: { label: '任务完成', icon: '✅', color: '#22c55e' },
}

// 获取工具步骤信息
const getToolStepInfo = (toolName) => {
  return toolStepMap[toolName] || { label: toolName, icon: '🔧', color: '#6b7280' }
}

// Agent 来源图标映射
const agentSourceMap = {
  academic_researcher: { icon: '◈', color: 'var(--agent-scholar)', bgColor: 'var(--agent-scholar-bg)' },
  code_craftsman: { icon: '⚙', color: 'var(--agent-code)', bgColor: 'var(--agent-code-bg)' },
  love_app: { icon: '♡', color: 'var(--agent-love)', bgColor: 'var(--agent-love-bg)' },
  yu_manus: { icon: '✦', color: 'var(--agent-super)', bgColor: 'var(--agent-super-bg)' },
}

// 获取 Agent 来源的图标配置
const getAgentSourceConfig = (agentSource) => {
  if (!agentSource) return null
  return agentSourceMap[agentSource] || null
}

// 安全解析 JSON（容错：解析失败返回 null）
const safeJsonParse = (str) => {
  if (!str || typeof str !== 'string') return null
  try {
    return JSON.parse(str)
  } catch (e) {
    return null
  }
}

// 从 tool_result content 提取摘要（容错版）
// 优先使用后端下发的摘要（step.content），降级时从原始JSON解析
const extractResultSummary = (content, toolName, detail) => {
  // 新格式：后端已生成摘要，content 就是中文摘要，detail 是原始JSON
  if (detail) {
    return content || ''
  }
  // 旧格式降级：content 是原始JSON，需要前端解析
  if (!content) return ''

  // 尝试匹配 "Tool xxx result: {json}" 格式
  const match = content.match(/Tool\s+\w+\s+result:\s*(\{[\s\S]*\})/)
  if (!match) {
    // 尝试直接解析整个 content 为 JSON（容错）
    const direct = safeJsonParse(content)
    if (direct) {
      // 直接 JSON 解析成功，尝试友好格式
      if (toolName === 'writeFile' && direct.success !== undefined) {
        return direct.success ? `✅文件写入成功｜路径：${direct.filePath || '未知'}，共 ${direct.linesWritten || 0} 行` : `❌文件写入失败｜${direct.message || '未知错误'}`
      }
      if (toolName === 'executeCode' && direct.exitCode !== undefined) {
        return direct.exitCode === 0 ? `⚡代码执行成功｜耗时 ${direct.executionTime || 0}ms` : `⚡代码执行失败｜退出码 ${direct.exitCode}`
      }
    }
    // 都失败了，截取前 80 字符
    return content.substring(0, 80)
  }

  const parsed = safeJsonParse(match[1])
  if (!parsed) {
    // JSON 解析失败，显示原始内容前 80 字符
    return content.substring(0, 80)
  }

  // 友好格式化
  if (toolName === 'searchKnowledgeBase') {
    const count = parsed.results ? parsed.results.length : (parsed.count || 0)
    return count > 0 ? `📖知识库检索｜召回 ${count} 条片段` : '📖知识库检索｜未找到相关文献'
  }
  if (toolName === 'searchPapers') {
    const count = parsed.totalFound || (parsed.results ? parsed.results.length : 0)
    return count > 0 ? `📚检索论文｜命中 ${count} 篇` : '📚检索论文｜未找到相关论文'
  }
  if (toolName === 'executeCode') {
    const exitCode = parsed.exitCode
    const time = parsed.executionTime || 0
    return exitCode === 0 ? `⚡代码执行成功｜耗时 ${time}ms` : `⚡代码执行失败｜退出码 ${exitCode}`
  }
  if (toolName === 'writeFile') {
    if (parsed.success) {
      return `✅文件写入成功｜路径：${parsed.filePath || '未知'}，共 ${parsed.linesWritten || 0} 行`
    }
    return `❌文件写入失败｜${parsed.message || '未知错误'}`
  }
  if (toolName === 'readFile') {
    return parsed.success ? `📂文件读取成功｜${parsed.filePath || '未知'}，共 ${parsed.totalLines || 0} 行` : '❌文件读取失败'
  }
  if (toolName === 'parsePDF') {
    return parsed.success ? `📄PDF 解析成功｜${parsed.pageCount || 0} 页` : '❌PDF 解析失败'
  }
  if (toolName === 'generateReport') {
    return parsed.success ? '📝报告生成成功' : '❌报告生成失败'
  }
  if (toolName === 'doTerminate') {
    return parsed.message || '✅任务结束'
  }
  // 未知工具：截取前 80 字符
  return content.substring(0, 80)
}

// 获取 tool_result 的详细内容（用于折叠展示）
// 优先使用后端下发的 detail 字段，降级时从 content 解析
const extractResultDetail = (content, toolName, detail) => {
  // 新格式：后端提供了 detail 原始JSON
  if (detail) {
    // 尝试解析 detail 为友好展示
    const parsed = safeJsonParse(detail)
    if (!parsed) {
      return [{ label: '原始数据', content: detail }]
    }

    // 代码执行结果：展示 stdout/stderr
    if (toolName === 'executeCode') {
      const parts = []
      if (parsed.stdout && parsed.stdout.trim()) {
        parts.push({ label: '输出', content: parsed.stdout.trim(), lang: '' })
      }
      if (parsed.stderr && parsed.stderr.trim()) {
        parts.push({ label: '错误', content: parsed.stderr.trim(), lang: '' })
      }
      return parts.length > 0 ? parts : null
    }

    // 论文搜索结果：展示论文标题列表
    if (toolName === 'searchPapers' && parsed.results && parsed.results.length > 0) {
      const papers = parsed.results.slice(0, 5).map((r, i) => {
        const title = r.title || r.name || '未知标题'
        const authors = r.authors ? ` (${Array.isArray(r.authors) ? r.authors.slice(0, 2).join(', ') : r.authors})` : ''
        return `${i + 1}. ${title}${authors}`
      })
      if (parsed.results.length > 5) {
        papers.push(`... 共 ${parsed.results.length} 篇`)
      }
      return [{ label: '论文列表', content: papers.join('\n'), lang: '' }]
    }

    // 知识库检索结果：展示标题列表
    if (toolName === 'searchKnowledgeBase' && parsed.results && parsed.results.length > 0) {
      const items = parsed.results.slice(0, 5).map((r, i) => {
        const title = r.title || r.fileName || '未知文献'
        return `${i + 1}. ${title}`
      })
      return [{ label: '文献列表', content: items.join('\n'), lang: '' }]
    }

    // 其他工具：展示格式化 JSON
    return [{ label: '原始数据', content: JSON.stringify(parsed, null, 2) }]
  }

  // 旧格式降级：从 content 解析
  if (!content) return null

  const match = content.match(/Tool\s+\w+\s+result:\s*(\{[\s\S]*\})/)
  const parsed = match ? safeJsonParse(match[1]) : safeJsonParse(content)
  if (!parsed) return null

  // 代码执行结果：展示 stdout/stderr（可折叠）
  if (toolName === 'executeCode') {
    const parts = []
    if (parsed.stdout && parsed.stdout.trim()) {
      parts.push({ label: '输出', content: parsed.stdout.trim(), lang: '' })
    }
    if (parsed.stderr && parsed.stderr.trim()) {
      parts.push({ label: '错误', content: parsed.stderr.trim(), lang: '' })
    }
    return parts.length > 0 ? parts : null
  }

  // 论文搜索结果：展示论文标题列表
  if (toolName === 'searchPapers' && parsed.results && parsed.results.length > 0) {
    const papers = parsed.results.slice(0, 5).map((r, i) => {
      const title = r.title || r.name || '未知标题'
      const authors = r.authors ? ` (${Array.isArray(r.authors) ? r.authors.slice(0, 2).join(', ') : r.authors})` : ''
      return `${i + 1}. ${title}${authors}`
    })
    if (parsed.results.length > 5) {
      papers.push(`... 共 ${parsed.results.length} 篇`)
    }
    return [{ label: '论文列表', content: papers.join('\n'), lang: '' }]
  }

  // 知识库检索结果：展示标题列表
  if (toolName === 'searchKnowledgeBase' && parsed.results && parsed.results.length > 0) {
    const items = parsed.results.slice(0, 5).map((r, i) => {
      const title = r.title || r.fileName || '未知文献'
      return `${i + 1}. ${title}`
    })
    return [{ label: '文献列表', content: items.join('\n'), lang: '' }]
  }

  return null
}

// ═══════════ 折叠面板中的友好卡片渲染 ═══════════
// 缓存：避免同一 rawText 在模板中被多次调用 formatToolResultCard 重复解析
const _cardCache = new Map()

// 获取工具结果卡片（带缓存）
const getToolResultCard = (msg, index) => {
  const rawText = msg._rawToolResults?.[index]
  if (!rawText) return null

  const cacheKey = msg.id + '-' + index
  if (_cardCache.has(cacheKey)) return _cardCache.get(cacheKey)

  const card = formatToolResultCard(rawText)
  _cardCache.set(cacheKey, card)

  // 调试日志
  console.log('[ToolResultCard] msgId:', msg.id, 'index:', index, 'toolName:', card?.title, 'raw:', rawText.substring(0, 150))

  return card
}

// 将 tool_result 原始文本解析为友好卡片数据
// 返回 { icon, title, summary, details[] } 或 null（降级为原始文本）
const formatToolResultCard = (rawText) => {
  if (!rawText) return null

  // 原始数据打印到控制台用于调试
  console.log('[ToolResult] raw:', rawText)

  // 尝试从 "Tool xxx result: {json}" 格式提取
  const match = rawText.match(/Tool\s+(\w+)\s+result:\s*(\{[\s\S]*\})/)
  let toolName = ''
  let parsed = null

  if (match) {
    toolName = match[1]
    parsed = safeJsonParse(match[2])
  } else {
    // 尝试直接解析整段为 JSON
    parsed = safeJsonParse(rawText)
  }

  // 工具名推断（如果还没拿到）
  if (parsed && !toolName) {
    if (parsed.exitCode !== undefined) toolName = 'executeCode'
    else if (parsed.success !== undefined && parsed.filePath !== undefined) toolName = 'writeFile'
    else if (parsed.success !== undefined && parsed.totalLines !== undefined) toolName = 'readFile'
    else if (parsed.results && parsed.results[0]?.title) toolName = 'searchPapers'
    else if (parsed.results && parsed.results[0]?.fileName) toolName = 'searchKnowledgeBase'
  }

  if (!parsed) return null // JSON 解析失败，降级

  const toolInfo = getToolStepInfo(toolName)

  // writeFile
  if (toolName === 'writeFile') {
    return {
      icon: toolInfo.icon,
      title: '文件写入',
      summary: parsed.success
        ? `✅文件写入成功｜路径：${parsed.filePath || '未知'}，共 ${parsed.linesWritten || 0} 行`
        : `❌文件写入失败｜${parsed.message || '未知错误'}`,
      details: parsed.success ? null : parsed.message ? [{ label: '错误信息', content: parsed.message }] : null,
    }
  }

  // searchPapers
  if (toolName === 'searchPapers') {
    const count = parsed.totalFound || (parsed.results ? parsed.results.length : 0)
    const details = []
    if (parsed.results && parsed.results.length > 0) {
      const items = parsed.results.slice(0, 5).map((r, i) => {
        const title = r.title || r.name || '未知标题'
        const year = r.year ? ` (${r.year})` : ''
        return `${i + 1}. ${title}${year}`
      })
      if (parsed.results.length > 5) items.push(`... 共 ${parsed.results.length} 篇`)
      details.push({ label: '论文列表', content: items.join('\n') })
    }
    return {
      icon: '📚',
      title: '检索论文',
      summary: count > 0 ? `📚检索论文｜命中 ${count} 篇` : '📚检索论文｜未找到相关论文',
      details: details.length > 0 ? details : null,
    }
  }

  // searchKnowledgeBase
  if (toolName === 'searchKnowledgeBase') {
    const count = parsed.results ? parsed.results.length : (parsed.count || 0)
    const details = []
    if (parsed.results && parsed.results.length > 0) {
      const items = parsed.results.slice(0, 5).map((r, i) => {
        const title = r.title || r.fileName || '未知文献'
        return `${i + 1}. ${title}`
      })
      details.push({ label: '文献列表', content: items.join('\n') })
    }
    return {
      icon: '📖',
      title: '知识库检索',
      summary: count > 0 ? `📖知识库检索｜召回 ${count} 条片段` : '📖知识库检索｜未找到相关文献',
      details: details.length > 0 ? details : null,
    }
  }

  // executeCode
  if (toolName === 'executeCode') {
    const exitCode = parsed.exitCode
    const time = parsed.executionTime || 0
    const details = []
    if (parsed.stdout && parsed.stdout.trim()) {
      details.push({ label: '输出', content: parsed.stdout.trim() })
    }
    if (parsed.stderr && parsed.stderr.trim()) {
      details.push({ label: '错误', content: parsed.stderr.trim() })
    }
    return {
      icon: '⚡',
      title: '代码执行',
      summary: exitCode === 0
        ? `⚡代码执行成功｜耗时 ${time}ms`
        : `⚡代码执行失败｜退出码 ${exitCode}`,
      details: details.length > 0 ? details : null,
    }
  }

  // readFile
  if (toolName === 'readFile') {
    return {
      icon: '📂',
      title: '文件读取',
      summary: parsed.success
        ? `📂文件读取成功｜${parsed.filePath || '未知'}，共 ${parsed.totalLines || 0} 行`
        : '❌文件读取失败',
      details: null,
    }
  }

  // parsePDF
  if (toolName === 'parsePDF') {
    return {
      icon: '📄',
      title: 'PDF 解析',
      summary: parsed.success
        ? `📄PDF 解析成功｜${parsed.pageCount || 0} 页`
        : '❌PDF 解析失败',
      details: null,
    }
  }

  // generateReport
  if (toolName === 'generateReport') {
    // 防御性解析：后端可能被 JSON 双重编码，filePath 可能是 "xxx.pdf"、reports/xxx.pdf、或被引号包裹
    let filePath = parsed.filePath
    if (filePath && typeof filePath === 'string') {
      // 去掉首尾多余的引号（双重 JSON 编码场景）
      filePath = filePath.replace(/^["']+|["']+$/g, '').trim()
      // 如果只有文件名（无目录前缀），补充 reports/ 前缀
      if (filePath && !filePath.includes('/')) {
        filePath = 'reports/' + filePath
      }
    }
    const downloadUrl = parsed.success && filePath
      ? `/api/workspace/download?path=${encodeURIComponent(filePath)}&agentType=academic-researcher`
      : null
    return {
      icon: '📝',
      title: '报告生成',
      summary: parsed.success ? `📝报告生成成功｜${filePath || ''}` : '❌报告生成失败',
      details: null,
      downloadUrl,
    }
  }

  // doTerminate
  if (toolName === 'doTerminate') {
    return {
      icon: '✅',
      title: '任务结束',
      summary: parsed.message || '✅任务结束',
      details: null,
    }
  }

  // 未知工具：返回通用卡片（不裸输出 JSON）
  return {
    icon: toolInfo.icon,
    title: toolName || '工具结果',
    summary: rawText.substring(0, 80) + (rawText.length > 80 ? '...' : ''),
    details: [{ label: '原始数据', content: JSON.stringify(parsed, null, 2) }],
  }
}

const formatTime = (time) => {
  if (!time) return ''
  const d = new Date(time)
  return d.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit' })
}

// Markdown 渲染
const renderMarkdown = (text) => {
  if (!text) return ''
  try {
    return marked.parse(text)
  } catch (e) {
    return text
  }
}

// 切换折叠面板
const togglePanel = (key) => {
  collapsedPanels.value[key] = !collapsedPanels.value[key]
}

const isPanelCollapsed = (key) => {
  return collapsedPanels.value[key] !== false // 默认折叠
}

// 自动滚动
const scrollToBottom = async () => {
  await nextTick()
  if (scrollContainer.value) {
    scrollContainer.value.scrollTop = scrollContainer.value.scrollHeight
  }
}

watch(() => props.messages.length, () => {
  _cardCache.clear()  // 消息数量变化时清理缓存
  scrollToBottom()
})
watch(
  () => props.messages.map((m) => m.content + (m.thinking || '') + (m.toolCalls || []).join('') + (m.thinkingSteps || []).map(s => s.type + s.content).join('')).join(''),
  () => scrollToBottom()
)
onMounted(() => scrollToBottom())
</script>

<template>
  <div class="chat-window" ref="scrollContainer">
    <!-- 空状态 -->
    <div v-if="messages.length === 0" class="chat-window__empty">
      <span class="empty-icon">{{ agentConfig.icon || '✦' }}</span>
      <h3 class="empty-title">{{ agentConfig.label || '智能体' }}</h3>
      <p class="empty-desc">输入你的问题，开始对话</p>
    </div>

    <!-- 消息列表 -->
    <div v-else class="chat-window__messages">
      <div
        v-for="msg in messages"
        :key="msg.id"
        class="message"
        :class="[`message--${msg.role}`]"
      >
        <!-- AI 消息 -->
        <template v-if="msg.role === 'assistant'">
          <div class="message__avatar">
            <span
              v-if="getAgentSourceConfig(msg.agentSource)"
              class="avatar-icon"
              :style="{ color: getAgentSourceConfig(msg.agentSource).color, backgroundColor: getAgentSourceConfig(msg.agentSource).bgColor }"
            >
              {{ getAgentSourceConfig(msg.agentSource).icon }}
            </span>
            <span
              v-else
              class="avatar-icon"
              :style="{ color: agentConfig.color, backgroundColor: agentConfig.bgColor }"
            >
              {{ agentConfig.icon || '✦' }}
            </span>
          </div>
          <div class="message__body">

            <!-- ═══════════ isJson=true：代码工匠/学术研究员 ═══════════ -->
            <template v-if="agentConfig.isJson">
              <!-- 步骤进度 -->
              <div v-if="msg.step" class="message__step">
                <span class="step-badge">Step {{ msg.step }}</span>
              </div>

              <!-- 实时思考过程（流式期间显示） -->
              <div v-if="msg.thinkingSteps && msg.thinkingSteps.length > 0 && msg.isStreaming" class="thinking-steps">
                <div
                  v-for="(step, idx) in msg.thinkingSteps"
                  :key="idx"
                  class="thinking-step"
                  :class="[`thinking-step--${step.type}`, { 'thinking-step--active': idx === msg.thinkingSteps.length - 1 && msg.isStreaming }]"
                >
                  <!-- 步骤事件 -->
                  <template v-if="step.type === 'step'">
                    <div class="thinking-step__line thinking-step__line--step">
                      <span class="thinking-step__dot thinking-step__dot--step">▶</span>
                      <span class="thinking-step__text">{{ step.content }}</span>
                    </div>
                  </template>

                  <!-- 思考事件：灰色小字 + loading 旋转图标 -->
                  <template v-else-if="step.type === 'thinking'">
                    <div class="thinking-step__line thinking-step__line--thinking">
                      <span class="thinking-step__icon thinking-step__icon--spin">💭</span>
                      <span class="thinking-step__text thinking-step__text--thinking">正在分析问题...</span>
                      <span v-if="step.elapsed" class="thinking-step__time">{{ step.elapsed }}s</span>
                    </div>
                  </template>

                  <!-- 工具调用事件：蓝色标签 -->
                  <template v-else-if="step.type === 'tool_call'">
                    <div class="thinking-step__line thinking-step__line--tool-call">
                      <span class="thinking-step__icon">{{ step.toolIcon || '🔧' }}</span>
                      <span class="thinking-step__label thinking-step__label--tool-call" :style="{ color: getToolStepInfo(step.toolName).color }">
                        正在{{ step.toolLabel || step.toolName }}...
                      </span>
                      <span v-if="step.elapsed" class="thinking-step__time">{{ step.elapsed }}s</span>
                    </div>
                  </template>

                  <!-- 工具结果事件：绿色摘要标签 + 可折叠详情 -->
                  <template v-else-if="step.type === 'tool_result'">
                    <div class="thinking-step__line thinking-step__line--tool-result">
                      <span class="thinking-step__icon">{{ step.toolIcon || '📋' }}</span>
                      <span class="thinking-step__label thinking-step__label--tool-result">
                        {{ extractResultSummary(step.content, step.toolName, step.detail) }}
                      </span>
                      <span v-if="step.elapsed" class="thinking-step__time">{{ step.elapsed }}s</span>
                      <!-- 可折叠详情按钮 -->
                      <button
                        v-if="extractResultDetail(step.content, step.toolName, step.detail)"
                        class="thinking-step__detail-toggle"
                        @click.stop="togglePanel('detail-' + idx)"
                      >
                        {{ isPanelCollapsed('detail-' + idx) ? '展开' : '收起' }}
                      </button>
                    </div>
                    <!-- 可折叠详情区域 -->
                    <div
                      v-if="extractResultDetail(step.content, step.toolName, step.detail) && !isPanelCollapsed('detail-' + idx)"
                      class="thinking-step__detail"
                    >
                      <template v-for="(part, pi) in extractResultDetail(step.content, step.toolName, step.detail)" :key="pi">
                        <div class="thinking-step__detail-label">{{ part.label }}</div>
                        <pre class="thinking-step__detail-code">{{ part.content }}</pre>
                      </template>
                    </div>
                  </template>

                  <!-- 回答事件 -->
                  <template v-else-if="step.type === 'answer'">
                    <div class="thinking-step__line thinking-step__line--answer">
                      <span class="thinking-step__icon">✍️</span>
                      <span class="thinking-step__label thinking-step__label--answer">正在生成回答...</span>
                    </div>
                  </template>
                </div>

                <!-- 当前正在进行的动画指示器 -->
                <div v-if="msg.isStreaming" class="thinking-step thinking-step--loading">
                  <span class="thinking-step__loading-dots">
                    <span class="dot"></span><span class="dot"></span><span class="dot"></span>
                  </span>
                </div>
              </div>

              <!-- 思考过程（折叠面板，流式结束后显示） -->
              <div v-if="msg.thinking && !msg.isStreaming" class="panel panel--thinking">
                <div class="panel__header" @click="togglePanel(msg.id + '-thinking')">
                  <span class="panel__icon">💭</span>
                  <span class="panel__title">思考过程</span>
                  <span class="panel__toggle">{{ isPanelCollapsed(msg.id + '-thinking') ? '▸' : '▾' }}</span>
                </div>
                <div v-show="!isPanelCollapsed(msg.id + '-thinking')" class="panel__body panel__body--thinking">
                  <div v-html="renderMarkdown(msg.thinking)"></div>
                </div>
              </div>

              <!-- 工具调用（折叠面板，流式结束后显示） -->
              <div v-if="msg.toolCalls && msg.toolCalls.length && !msg.isStreaming" class="panel panel--tools">
                <div class="panel__header" @click="togglePanel(msg.id + '-tools')">
                  <span class="panel__icon">🔧</span>
                  <span class="panel__title">工具调用 ({{ msg.toolCalls.length }})</span>
                  <span class="panel__toggle">{{ isPanelCollapsed(msg.id + '-tools') ? '▸' : '▾' }}</span>
                </div>
                <div v-show="!isPanelCollapsed(msg.id + '-tools')" class="panel__body">
                  <div v-for="(tc, i) in msg.toolCalls" :key="i" class="tool-call-item">
                    <div v-html="renderMarkdown(tc)"></div>
                  </div>
                </div>
              </div>

              <!-- 执行结果（折叠面板，流式结束后显示） -->
              <div v-if="msg.toolResults && msg.toolResults.length && !msg.isStreaming" class="panel panel--results">
                <div class="panel__header" @click="togglePanel(msg.id + '-results')">
                  <span class="panel__icon">📋</span>
                  <span class="panel__title">执行结果 ({{ msg.toolResults.length }})</span>
                  <span class="panel__toggle">{{ isPanelCollapsed(msg.id + '-results') ? '▸' : '▾' }}</span>
                </div>
                <div v-show="!isPanelCollapsed(msg.id + '-results')" class="panel__body">
                  <div v-for="(tr, i) in msg.toolResults" :key="i" class="tool-result-item">
                    <!-- 优先使用原始 JSON 解析为友好卡片 -->
                    <template v-if="getToolResultCard(msg, i)">
                      <div class="result-card">
                        <div class="result-card__header">
                          <span class="result-card__icon">{{ getToolResultCard(msg, i).icon }}</span>
                          <span class="result-card__summary">{{ getToolResultCard(msg, i).summary }}</span>
                        </div>
                        <a
                          v-if="getToolResultCard(msg, i).downloadUrl"
                          class="result-card__download"
                          :href="getToolResultCard(msg, i).downloadUrl + '&token=' + downloadToken"
                          target="_blank"
                        >📥 下载文件</a>
                        <template v-if="getToolResultCard(msg, i).details">
                          <div
                            v-for="(detail, di) in getToolResultCard(msg, i).details"
                            :key="di"
                            class="result-card__detail"
                          >
                            <div class="result-card__detail-label">{{ detail.label }}</div>
                            <pre class="result-card__detail-content">{{ detail.content }}</pre>
                          </div>
                        </template>
                      </div>
                    </template>
                    <!-- 降级：Markdown 渲染（已格式化的友好文本） -->
                    <template v-else>
                      <div v-html="renderMarkdown(tr)"></div>
                    </template>
                  </div>
                </div>
              </div>

              <!-- 代码对比（diff 展示区） -->
              <div v-if="msg.diffs && msg.diffs.length" class="message__diffs">
                <DiffViewer
                  v-for="(d, i) in msg.diffs"
                  :key="i"
                  :old-code="d.oldCode"
                  :new-code="d.newCode"
                  :file-name="d.fileName"
                />
              </div>

              <!-- 主内容（Markdown 渲染 + 代码高亮） -->
              <div v-if="msg.content" class="message__content message__content--markdown">
                <div class="markdown-body" v-html="renderMarkdown(msg.content)"></div>
                <span v-if="msg.isStreaming" class="typing-cursor">▋</span>
              </div>

              <!-- 纯流式加载（无 content 但正在流式） -->
              <div v-else-if="msg.isStreaming && (!msg.thinkingSteps || msg.thinkingSteps.length === 0)" class="message__content message__content--loading">
                <span class="loading-dots">
                  <span class="dot"></span><span class="dot"></span><span class="dot"></span>
                </span>
              </div>
            </template>

            <!-- ═══════════ isJson=false：恋爱大师（纯文本流式） ═══════════ -->
            <template v-else>
              <div v-if="msg.content" class="message__content message__content--markdown">
                <div class="markdown-body" v-html="renderMarkdown(msg.content)"></div>
                <span v-if="msg.isStreaming" class="typing-cursor">▋</span>
              </div>
              <div v-else-if="msg.isStreaming" class="message__content message__content--loading">
                <span class="loading-dots">
                  <span class="dot"></span><span class="dot"></span><span class="dot"></span>
                </span>
              </div>
            </template>

            <span class="message__time">{{ formatTime(msg.time) }}</span>
          </div>
        </template>

        <!-- 用户消息 -->
        <template v-else>
          <div class="message__body message__body--user">
            <div class="message__content message__content--user">
              <span class="content-text">{{ msg.content }}</span>
            </div>
            <span class="message__time message__time--user">{{ formatTime(msg.time) }}</span>
          </div>
          <div class="message__avatar">
            <div class="avatar-user">我</div>
          </div>
        </template>
      </div>
    </div>
  </div>
</template>

<style scoped>
.chat-window {
  flex: 1;
  overflow-y: auto;
  padding: var(--space-6);
  background: var(--color-bg-page);
}

/* ── 空状态 ── */
.chat-window__empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  height: 100%;
  gap: var(--space-3);
}
.empty-icon { font-size: 48px; opacity: 0.5; }
.empty-title { font-size: var(--text-xl); font-weight: var(--font-semibold); color: var(--color-text-primary); }
.empty-desc { font-size: var(--text-sm); color: var(--color-text-tertiary); }

/* ── 消息列表 ── */
.chat-window__messages {
  max-width: 820px;
  margin: 0 auto;
  display: flex;
  flex-direction: column;
  gap: var(--space-6);
}

/* ── 单条消息 ── */
.message { display: flex; align-items: flex-start; gap: var(--space-3); }
.message--user { flex-direction: row-reverse; }

/* ── 头像 ── */
.message__avatar { flex-shrink: 0; }
.avatar-icon {
  width: 32px; height: 32px; border-radius: var(--radius-md);
  display: flex; align-items: center; justify-content: center; font-size: var(--text-md);
}
.avatar-user {
  width: 32px; height: 32px; border-radius: var(--radius-md);
  background: var(--color-primary); color: var(--color-text-inverse);
  display: flex; align-items: center; justify-content: center;
  font-size: var(--text-xs); font-weight: var(--font-medium);
}

/* ── 消息体 ── */
.message__body {
  max-width: 80%;
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}
.message__body--user { align-items: flex-end; }

/* ── 步骤进度 ── */
.message__step { margin-bottom: var(--space-1); }
.step-badge {
  display: inline-block;
  padding: 2px 8px;
  border-radius: var(--radius-sm);
  background: var(--color-primary-bg, #eef2ff);
  color: var(--color-primary);
  font-size: var(--text-xs);
  font-weight: var(--font-medium);
}

/* ── 实时思考步骤 ── */
.thinking-steps {
  border: 1px solid var(--color-border-light);
  border-radius: var(--radius-md);
  background: var(--color-bg-surface);
  padding: var(--space-3);
  margin-bottom: var(--space-2);
  max-height: 400px;
  overflow-y: auto;
}

.thinking-step {
  display: flex;
  align-items: flex-start;
  padding: var(--space-1) 0;
  animation: fadeInStep 0.3s ease;
}

.thinking-step--loading {
  padding: var(--space-2) 0 var(--space-1);
  justify-content: center;
}

@keyframes fadeInStep {
  from { opacity: 0; transform: translateY(-4px); }
  to { opacity: 1; transform: translateY(0); }
}

.thinking-step__line {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  width: 100%;
  padding: 3px 0;
}

.thinking-step__icon {
  font-size: var(--text-sm);
  flex-shrink: 0;
  width: 20px;
  text-align: center;
}

/* 思考图标旋转动画 */
.thinking-step__icon--spin {
  animation: spin 1.5s linear infinite;
  display: inline-block;
}
@keyframes spin {
  from { transform: rotate(0deg); }
  to { transform: rotate(360deg); }
}

.thinking-step__dot {
  font-size: 10px;
  color: var(--color-text-tertiary);
  flex-shrink: 0;
  width: 20px;
  text-align: center;
}

.thinking-step__text {
  font-size: var(--text-sm);
  color: var(--color-text-secondary);
  flex: 1;
}

/* 思考事件：灰色小字 */
.thinking-step__text--thinking {
  font-style: italic;
  color: var(--color-text-tertiary);
}

.thinking-step__label {
  font-size: var(--text-sm);
  font-weight: var(--font-medium);
  flex: 1;
}

/* 工具调用事件：蓝色标签 */
.thinking-step__label--tool-call {
  color: var(--color-primary);
}

/* 工具结果事件：绿色摘要标签 */
.thinking-step__label--tool-result {
  color: #10b981;
}

/* 回答事件 */
.thinking-step__label--answer {
  color: var(--color-primary);
}

.thinking-step__time {
  font-size: var(--text-xs);
  color: var(--color-text-tertiary);
  flex-shrink: 0;
  font-family: 'JetBrains Mono', 'Consolas', 'Microsoft YaHei', monospace;
}

/* 工具调用步骤 - 蓝色系 */
.thinking-step--tool_call .thinking-step__line {
  background: rgba(59, 130, 246, 0.04);
  border-radius: var(--radius-sm);
  padding: 4px 8px;
}

/* 工具结果步骤 - 绿色系 */
.thinking-step--tool_result .thinking-step__line {
  background: rgba(16, 185, 129, 0.04);
  border-radius: var(--radius-sm);
  padding: 4px 8px;
}

/* 工具结果详情折叠按钮 */
.thinking-step__detail-toggle {
  font-size: 11px;
  color: var(--color-primary);
  background: none;
  border: 1px solid var(--color-border-light);
  border-radius: 4px;
  padding: 0 6px;
  cursor: pointer;
  flex-shrink: 0;
  line-height: 1.6;
  transition: all var(--duration-fast) var(--ease-default);
}
.thinking-step__detail-toggle:hover {
  background: var(--color-primary-bg, #eef2ff);
}

/* 工具结果详情区域 */
.thinking-step__detail {
  margin: 4px 0 0 28px;
  padding: 8px 10px;
  background: var(--color-bg-hover);
  border-radius: var(--radius-sm);
  border: 1px solid var(--color-border-lighter, #f3f4f6);
  max-height: 200px;
  overflow-y: auto;
  animation: fadeInStep 0.2s ease;
}
.thinking-step__detail-label {
  font-size: 11px;
  color: var(--color-text-tertiary);
  font-weight: var(--font-medium);
  margin-bottom: 4px;
}
.thinking-step__detail-code {
  font-size: 12px;
  line-height: 1.5;
  color: var(--color-text-secondary);
  white-space: pre-wrap;
  word-break: break-word;
  margin: 0;
  font-family: 'JetBrains Mono', 'Consolas', 'Microsoft YaHei', 'PingFang SC', monospace;
  max-height: 160px;
  overflow-y: auto;
}

/* 思考步骤 - 灰色系 */
.thinking-step--thinking .thinking-step__line {
  background: rgba(107, 114, 128, 0.04);
  border-radius: var(--radius-sm);
  padding: 4px 8px;
}

/* 回答步骤 */
.thinking-step--answer .thinking-step__line {
  background: rgba(99, 102, 241, 0.06);
  border-radius: var(--radius-sm);
  padding: 4px 8px;
}

/* 加载动画（思考步骤底部） */
.thinking-step__loading-dots {
  display: flex;
  gap: 4px;
  padding: 2px 0;
}
.thinking-step__loading-dots .dot {
  width: 6px; height: 6px; border-radius: 50%;
  background: var(--color-text-tertiary);
  animation: bounce 1.4s infinite ease-in-out;
}
.thinking-step__loading-dots .dot:nth-child(2) { animation-delay: 0.2s; }
.thinking-step__loading-dots .dot:nth-child(3) { animation-delay: 0.4s; }

/* ── 折叠面板 ── */
.panel {
  border: 1px solid var(--color-border-light);
  border-radius: var(--radius-md);
  overflow: hidden;
  background: var(--color-bg-surface);
}
.panel__header {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  cursor: pointer;
  user-select: none;
  background: var(--color-bg-hover);
  transition: background var(--duration-fast) var(--ease-default);
}
.panel__header:hover { background: var(--color-bg-active, #f3f4f6); }
.panel__icon { font-size: var(--text-sm); }
.panel__title { font-size: var(--text-sm); font-weight: var(--font-medium); color: var(--color-text-secondary); flex: 1; }
.panel__toggle { font-size: var(--text-xs); color: var(--color-text-tertiary); }
.panel__body { padding: var(--space-3); font-size: var(--text-sm); color: var(--color-text-secondary); }
.panel__body--thinking { background: #fffbeb; font-style: italic; }

.tool-call-item, .tool-result-item {
  padding: var(--space-2) 0;
  border-bottom: 1px solid var(--color-border-lighter, #f3f4f6);
  max-height: 400px;
  overflow-y: auto;
}
.tool-call-item:last-child, .tool-result-item:last-child { border-bottom: none; }

/* ── 友好结果卡片 ── */
.result-card {
  background: var(--color-bg-hover);
  border-radius: var(--radius-md);
  border: 1px solid var(--color-border-lighter, #f3f4f6);
  overflow: hidden;
}
.result-card__header {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
}
.result-card__icon {
  font-size: var(--text-md);
  flex-shrink: 0;
}
.result-card__summary {
  font-size: var(--text-sm);
  font-weight: var(--font-medium);
  color: var(--color-text-primary);
  line-height: 1.5;
}
.result-card__download {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  margin: 0 var(--space-3) var(--space-2);
  padding: 4px 12px;
  font-size: var(--text-xs);
  font-weight: var(--font-medium);
  color: var(--color-primary);
  background: var(--color-primary-bg, #eef2ff);
  border: 1px solid var(--color-border-light);
  border-radius: var(--radius-sm);
  text-decoration: none;
  cursor: pointer;
  transition: all var(--duration-fast) var(--ease-default);
}
.result-card__download:hover {
  background: var(--color-primary);
  color: var(--color-text-inverse);
  border-color: var(--color-primary);
}
.result-card__detail {
  border-top: 1px solid var(--color-border-lighter, #f3f4f6);
  padding: var(--space-2) var(--space-3);
}
.result-card__detail-label {
  font-size: 11px;
  color: var(--color-text-tertiary);
  font-weight: var(--font-medium);
  margin-bottom: 4px;
}
.result-card__detail-content {
  font-size: 12px;
  line-height: 1.5;
  color: var(--color-text-secondary);
  white-space: pre-wrap;
  word-break: break-word;
  margin: 0;
  font-family: 'JetBrains Mono', 'Consolas', 'Microsoft YaHei', 'PingFang SC', monospace;
  max-height: 300px;
  overflow-y: auto;
  background: var(--color-bg-surface);
  border-radius: var(--radius-sm);
  padding: var(--space-2);
}

/* ── 消息内容 ── */
.message__content {
  padding: var(--space-3) var(--space-4);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
  border: 1px solid var(--color-border-light);
  font-size: var(--text-base);
  line-height: var(--leading-relaxed);
  color: var(--color-text-primary);
  word-break: break-word;
}
.message__content--user {
  background: var(--color-primary);
  color: var(--color-text-inverse);
  border-color: transparent;
}
.message__content--markdown {
  white-space: normal;
}
.content-text { white-space: pre-wrap; }

/* ── Markdown 渲染样式 ── */
.markdown-body :deep(h1),
.markdown-body :deep(h2),
.markdown-body :deep(h3) {
  margin: var(--space-3) 0 var(--space-2);
  font-weight: var(--font-semibold);
  color: var(--color-text-primary);
}
.markdown-body :deep(h1) { font-size: var(--text-xl); }
.markdown-body :deep(h2) { font-size: var(--text-lg); }
.markdown-body :deep(h3) { font-size: var(--text-md); }
.markdown-body :deep(p) { margin: var(--space-2) 0; }
.markdown-body :deep(ul),
.markdown-body :deep(ol) { margin: var(--space-2) 0; padding-left: var(--space-5); }
.markdown-body :deep(li) { margin: var(--space-1) 0; }
.markdown-body :deep(code) {
  background: #f3f4f6;
  padding: 2px 6px;
  border-radius: 4px;
  font-family: 'Courier New', 'Microsoft YaHei', '微软雅黑',
    'PingFang SC', 'Hiragino Sans GB', 'Source Han Sans CN',
    'Noto Sans CJK SC', monospace;
  font-size: 0.875em;
  color: #dc2626;
}
.markdown-body :deep(pre) {
  background: #f8f9fa;
  border: 1px solid var(--color-border-light);
  border-radius: var(--radius-md);
  padding: var(--space-3);
  overflow-x: auto;
  margin: var(--space-3) 0;
}
.markdown-body :deep(pre code) {
  background: transparent;
  padding: 0;
  color: inherit;
  font-size: var(--text-sm);
  line-height: 1.6;
}
.markdown-body :deep(blockquote) {
  border-left: 3px solid var(--color-primary);
  padding-left: var(--space-3);
  margin: var(--space-2) 0;
  color: var(--color-text-secondary);
  background: var(--color-primary-bg, #eef2ff);
  padding: var(--space-2) var(--space-3);
  border-radius: 0 var(--radius-sm) var(--radius-sm) 0;
}
.markdown-body :deep(table) {
  border-collapse: collapse;
  width: 100%;
  margin: var(--space-3) 0;
}
.markdown-body :deep(th),
.markdown-body :deep(td) {
  border: 1px solid var(--color-border-light);
  padding: var(--space-2) var(--space-3);
  text-align: left;
}
.markdown-body :deep(th) { background: var(--color-bg-hover); font-weight: var(--font-medium); }

/* ── 加载动画 ── */
.message__content--loading { display: flex; align-items: center; padding: var(--space-4); }
.loading-dots { display: flex; gap: 4px; }
.loading-dots .dot {
  width: 8px; height: 8px; border-radius: 50%;
  background: var(--color-text-tertiary);
  animation: bounce 1.4s infinite ease-in-out;
}
.loading-dots .dot:nth-child(2) { animation-delay: 0.2s; }
.loading-dots .dot:nth-child(3) { animation-delay: 0.4s; }
@keyframes bounce {
  0%, 80%, 100% { transform: scale(0); }
  40% { transform: scale(1); }
}

/* ── 打字光标 ── */
.typing-cursor {
  display: inline-block;
  animation: blink 0.8s step-end infinite;
  color: var(--color-primary);
  margin-left: 1px;
}
@keyframes blink {
  0%, 100% { opacity: 1; }
  50% { opacity: 0; }
}

/* ── 时间 ── */
.message__time { font-size: var(--text-xs); color: var(--color-text-tertiary); padding-left: var(--space-1); }
.message__time--user { padding-left: 0; padding-right: var(--space-1); }

/* ── 响应式 ── */
@media (max-width: 768px) {
  .chat-window { padding: var(--space-4); }
  .message__body { max-width: 90%; }
}
</style>
