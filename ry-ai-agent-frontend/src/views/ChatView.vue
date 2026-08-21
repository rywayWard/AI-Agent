<!-- src/views/ChatView.vue -->
<!-- Notion/LifeOS 风格对话页：头部信息栏 + ChatWindow + ChatInput + 会话持久化 -->
<!-- isJson=true：解析 JSON 事件，只把 answer 类型交给 session_message 落库 -->
<!-- isJson=false（恋爱大师）：沿用旧逻辑，直接拼接纯文本，流结束后落库 -->
<script setup>
import { ref, computed, onMounted, onUnmounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import ChatWindow from '@/components/chat/ChatWindow.vue'
import ChatInput from '@/components/chat/ChatInput.vue'
import { connectSSE, connectSSEPost, createSession, getSessionMessages, updateSessionTitle } from '@/api'

const route = useRoute()
const router = useRouter()

// 智能体配置映射
const agentConfig = {
  'smart-assistant': {
    label: '智能助手',
    icon: '✦',
    color: 'var(--agent-super)',
    bgColor: 'var(--agent-super-bg)',
    apiPath: '/router/chat/sse',
    useChatId: false,
    isJson: true,
    agentType: 'smart_assistant',
  },
  'love-master': {
    label: '恋爱大师',
    icon: '♡',
    color: 'var(--agent-love)',
    bgColor: 'var(--agent-love-bg)',
    apiPath: '/ai/love_app/chat/sse',
    useChatId: true,
    isJson: false,
    agentType: 'love_app',
  },
  'code-craftsman': {
    label: '代码工匠',
    icon: '⚙',
    color: 'var(--agent-code)',
    bgColor: 'var(--agent-code-bg)',
    apiPath: '/agent/code/chat/sse',
    useChatId: false,
    isJson: true,
    acceptFiles: '.py,.js,.ts,.java,.go,.rs,.cpp,.c,.sql,.txt,.md,.json,.xml,.html,.css',
    agentType: 'code_craftsman',
  },
  'scholar': {
    label: '学术研究员',
    icon: '◈',
    color: 'var(--agent-scholar)',
    bgColor: 'var(--agent-scholar-bg)',
    apiPath: '/agent/academic/chat/sse',
    useChatId: false,
    isJson: true,
    acceptFiles: '.pdf',
    agentType: 'academic_researcher',
  },
  'super-agent': {
    label: '超级智能体',
    icon: '✦',
    color: 'var(--agent-super)',
    bgColor: 'var(--agent-super-bg)',
    apiPath: '/ai/manus/chat',
    useChatId: false,
    isJson: false,
    agentType: 'yu_manus',
  },
}

const agentType = computed(() => route.params.agentType)
const currentAgent = computed(() => agentConfig[agentType.value] || agentConfig['smart-assistant'])

// 路由来源标签：从最后一条 AI 消息中提取
const routeLabel = computed(() => {
  const lastAiMsg = [...messages.value].reverse().find(m => m.role === 'assistant')
  return lastAiMsg?.routeLabel || ''
})

// 消息列表
const messages = ref([])
const isStreaming = ref(false)
let currentEventSource = null

// 会话 ID（用于持久化）
const sessionId = ref('')
// 对话 ID（用于恋爱大师等需要 chatId 的接口）
const chatId = ref(`chat-${Date.now()}`)

// 标记是否已设置过标题（首次用户消息后自动更新）
let hasAutoTitled = false

// 从 URL query 中获取 sessionId
const initSessionFromRoute = () => {
  const sid = route.query.session
  if (sid) {
    sessionId.value = sid
    loadSessionMessages(sid)
  } else {
    sessionId.value = ''
    messages.value = []
    hasAutoTitled = false
  }
}

// 加载历史消息
const loadSessionMessages = async (sid) => {
  if (!sid) return
  try {
    const res = await getSessionMessages(sid)
    const dbMessages = res.data || []
    messages.value = []
    hasAutoTitled = true

    for (const msg of dbMessages) {
      if (msg.role === 'user') {
        messages.value.push({
          id: Date.now() + Math.random(),
          role: 'user',
          content: msg.content,
          time: new Date(msg.created_at),
        })
      } else if (msg.role === 'assistant') {
        messages.value.push({
          id: Date.now() + Math.random(),
          role: 'assistant',
          content: msg.content || '',
          thinking: '',
          toolCalls: [],
          toolResults: [],
          diffs: [],
          step: msg.step_number || 0,
          time: new Date(msg.created_at),
          isStreaming: false,
          thinkingSteps: [],
          stepStartTime: 0,
        })
      }
    }
  } catch (e) {
    console.error('Failed to load session messages:', e)
  }
}

// 添加用户消息
const addUserMessage = (content) => {
  messages.value.push({
    id: Date.now(),
    role: 'user',
    content,
    time: new Date(),
  })
}

// 添加 AI 消息（占位，后续追加内容）
const addAssistantMessage = () => {
  const msg = {
    id: Date.now() + 1,
    role: 'assistant',
    content: '',
    thinking: '',
    toolCalls: [],
    toolResults: [],
    _rawToolResults: [],  // 原始 JSON（后端下发），用于 formatToolResultCard 解析
    diffs: [],
    step: 0,
    time: new Date(),
    isStreaming: true,
    thinkingSteps: [],  // 实时思考步骤列表（仅前端展示，不存入数据库）
    stepStartTime: Date.now(),
  }
  messages.value.push(msg)
  // 【关键】返回 reactive proxy，不是原始对象
  return messages.value[messages.value.length - 1]
}

// 已上传文件列表（保留字段，当前由 ChatInput 直接上传到 /api/workspace/upload，
// 父组件 handleSend 读取 selectedFiles 元数据发送，无需此处再处理）
const uploadedFiles = ref([])

// 确保有 sessionId，没有则创建
const ensureSession = async () => {
  if (sessionId.value) return sessionId.value
  try {
    const res = await createSession(currentAgent.value.agentType || 'smart_assistant', '新对话')
    sessionId.value = res.data.sessionId
    router.replace({ query: { ...route.query, session: sessionId.value } })
    return sessionId.value
  } catch (e) {
    console.error('Failed to create session:', e)
    return ''
  }
}

// 自动更新会话标题 — 已移除
// 标题由后端 SessionService.tryAsyncGenerateTitle() 统一生成（LLM 优先，降级取前 20 字）
// 前端不再抢先更新，避免后端幂等检查被跳过导致标题永远停留在"新对话"

// ────────────────────── 工具名称中文映射 ──────────────────────

const toolNameMap = {
  searchKnowledgeBase: { label: '检索本地知识库', icon: '🔍' },
  searchPapers: { label: '搜索学术论文', icon: '🌐' },
  parsePDF: { label: '解析 PDF 文件', icon: '📄' },
  generateReport: { label: '生成研究报告', icon: '📝' },
  readFile: { label: '读取文件', icon: '📂' },
  writeFile: { label: '写入文件', icon: '💾' },
  executeCode: { label: '执行代码', icon: '⚡' },
  searchStackOverflow: { label: '搜索 Stack Overflow', icon: '🔍' },
  doTerminate: { label: '任务完成', icon: '✅' },
}

const getToolInfo = (toolName) => {
  return toolNameMap[toolName] || { label: toolName, icon: '🔧' }
}

// ────────────────────── 发送消息 ──────────────────────

const handleSend = async (content, files = []) => {
  if (isStreaming.value) return

  const sid = await ensureSession()

  // 提取 PDF 附件元数据（filePath + sourceName）
  const pdfAttachments = files
    .filter(f => f.filePath && f.sourceName)
    .map(f => ({ filePath: f.filePath, sourceName: f.sourceName }))

  let message = content
  // 非PDF代码文件仍然拼接内容
  const codeFiles = files.filter(f => !f.filePath)
  if (codeFiles.length > 0 && currentAgent.value.isJson) {
    const fileList = codeFiles.map(f =>
      `已上传文件: ${f.name}\n文件内容如下:\n\`\`\`\n${f.content}\n\`\`\``
    ).join('\n\n')
    message = `${fileList}\n\n用户需求: ${content}`
  }

  addUserMessage(content)
  const aiMsg = addAssistantMessage()

  // 保存原始文件内容
  if (files.length > 0) {
    aiMsg._originalFiles = files.map(f => ({ name: f.name, content: f.content }))
  }

  isStreaming.value = true

  // 如果有 PDF 附件，使用 POST SSE（支持请求体）
  if (pdfAttachments.length > 0) {
    const requestBody = {
      message,
      sessionId: sid || undefined,
      attachments: pdfAttachments,
    }

    currentEventSource = connectSSEPost(
      currentAgent.value.apiPath,
      requestBody,
      (rawData) => {
        if (currentAgent.value.isJson) {
          try {
            const event = JSON.parse(rawData)
            handleAgentEvent(event, aiMsg)
          } catch (e) {
            console.warn('SSE JSON parse error (fragment?), skipping:', e.message)
          }
        } else {
          aiMsg.content += rawData
        }
      },
      (error) => {
        console.error('SSE POST error:', error)
        aiMsg.isStreaming = false
        aiMsg.content += '\n\n⚠️ 连接中断，请重试'
        isStreaming.value = false
      }
    )
  } else {
    // 无附件：沿用 GET EventSource
    const params = { message }
    if (currentAgent.value.useChatId) {
      params.chatId = chatId.value
    }
    if (sid) {
      params.sessionId = sid
    }

    currentEventSource = connectSSE(
      currentAgent.value.apiPath,
      params,
      (rawData) => {
        if (currentAgent.value.isJson) {
          try {
            const event = JSON.parse(rawData)
            handleAgentEvent(event, aiMsg)
          } catch (e) {
            console.warn('SSE JSON parse error (fragment?), skipping:', e.message)
          }
        } else {
          if (rawData === '[DONE]') {
            aiMsg.isStreaming = false
            isStreaming.value = false
            if (currentEventSource) {
              currentEventSource.close()
              currentEventSource = null
            }
            setTimeout(() => {
              window.dispatchEvent(new CustomEvent('session-updated'))
            }, 5000)
            return
          }
          aiMsg.content += rawData
        }
      },
      (error) => {
        console.error('SSE error:', error)
        aiMsg.isStreaming = false
        aiMsg.content += '\n\n⚠️ 连接中断，请重试'
        isStreaming.value = false
        if (currentEventSource) {
          currentEventSource.close()
          currentEventSource = null
        }
      }
    )
  }
}

// ────────────────────── 处理 JSON 格式的 Agent 事件 ──────────────────────

const handleAgentEvent = (event, aiMsg) => {
  if (!event || !event.type) return
  const now = Date.now()
  const elapsed = aiMsg.stepStartTime ? ((now - aiMsg.stepStartTime) / 1000).toFixed(1) : '0.0'

  // 如果事件携带 agent_source，更新到消息对象（用于前端渲染不同 Agent 图标）
  if (event.agent_source) {
    aiMsg.agentSource = event.agent_source
  }

  switch (event.type) {
    case 'meta':
      // 路由来源标记（智能助手路由时推送）
      aiMsg.routeSource = event.source || ''
      aiMsg.routeLabel = event.label || ''
      break

    case 'handoff':
      // 多 Agent 协作切换标记
      if (event.agent_source) {
        aiMsg.agentSource = event.agent_source
      }
      break

    case 'step':
      aiMsg.step = event.step
      if (event.step > 0) {
        aiMsg.stepStartTime = now
      }
      // 推送步骤到 thinkingSteps（仅前端展示，不落库）
      if (event.content && event.content.startsWith('Step')) {
        aiMsg.thinkingSteps.push({
          type: 'step',
          content: event.content,
          step: event.step,
          time: now,
        })
      }
      break

    case 'thinking':
      aiMsg.thinking = (aiMsg.thinking || '') + event.content + '\n\n'
      // 推送 thinking 到 thinkingSteps（仅前端展示，不落库）
      aiMsg.thinkingSteps.push({
        type: 'thinking',
        content: event.content,
        step: event.step,
        time: now,
        elapsed,
      })
      break

    case 'tool_call':
      {
        const toolInfo = getToolInfo(event.toolName)
        const formatted = formatToolCall(event.content)
        const calls = aiMsg.toolCalls || []

        // 去重合并逻辑
        const lastCall = calls[calls.length - 1]
        if (lastCall && formatted.includes('writeFile') && lastCall.includes('writeFile')) {
          const getName = (s) => {
            const m = s.match(/writeFile.*?→\s*`([^`]+)`/)
            return m ? m[1] : ''
          }
          if (getName(formatted) === getName(lastCall)) {
            aiMsg.toolCalls = [...calls.slice(0, -1), formatted]
            break
          }
        }
        if (lastCall && formatted.includes('executeCode') && lastCall.includes('executeCode')) {
          aiMsg.toolCalls = [...calls.slice(0, -1), formatted]
          break
        }

        aiMsg.toolCalls = [...calls, formatted]

        // 推送 tool_call 到 thinkingSteps（仅前端展示，不落库）
        aiMsg.thinkingSteps.push({
          type: 'tool_call',
          content: event.content,
          toolName: event.toolName,
          toolLabel: toolInfo.label,
          toolIcon: toolInfo.icon,
          step: event.step,
          time: now,
          elapsed,
        })

        // 处理 writeFile diff
        if (formatted.includes('writeFile') && aiMsg._originalFiles && aiMsg._originalFiles.length > 0) {
          const match = event.content.match(/Args:\s*(\{[\s\S]*\})/)
          if (match) {
            try {
              const args = JSON.parse(match[1])
              if (args.filePath && args.content) {
                let original = aiMsg._originalFiles.find(f =>
                  args.filePath === f.name || args.filePath.endsWith(f.name) || f.name.endsWith(args.filePath)
                )
                if (!original && aiMsg._originalFiles.length === 1) {
                  original = aiMsg._originalFiles[0]
                }
                if (!original && aiMsg._originalFiles.length > 1) {
                  let bestMatch = null
                  let bestScore = 0
                  for (const f of aiMsg._originalFiles) {
                    const oldLines = new Set(f.content.split('\n').map(l => l.trim()).filter(Boolean))
                    const newLines = new Set(args.content.split('\n').map(l => l.trim()).filter(Boolean))
                    let common = 0
                    oldLines.forEach(l => { if (newLines.has(l)) common++ })
                    const score = common / Math.max(oldLines.size, newLines.size, 1)
                    if (score > bestScore) {
                      bestScore = score
                      bestMatch = f
                    }
                  }
                  if (bestScore > 0.2) original = bestMatch
                }
                if (original) {
                  aiMsg.diffs = [...(aiMsg.diffs || []), {
                    fileName: `${original.name} → ${args.filePath}`,
                    oldCode: original.content,
                    newCode: args.content,
                  }]
                }
              }
            } catch (e) {
              // 解析失败忽略
            }
          }
        }
      }
      break

    case 'tool_result':
      {
        const toolInfo = getToolInfo(event.toolName)
        // 后端新格式：content=用户可读摘要，detail=原始完整JSON
        // 向下兼容：如果没有detail，content就是原始数据
        const summary = event.content || ''
        const detail = event.detail || null  // 原始JSON（可选）
        const rawContent = detail || summary  // 优先用detail作为原始数据，否则用content
        const formatted = detail ? summary : formatToolResult(summary)  // 有detail时content已是摘要

        // 调试日志
        console.log('[ToolResult] toolName:', event.toolName, '| summary:', summary?.substring(0, 100), '| hasDetail:', !!detail)

        const results = aiMsg.toolResults || []
        const rawResults = aiMsg._rawToolResults || []

        // 过滤不需要展示的结果
        if (formatted.includes('❌') && formatted.includes('readFile')) break
        if (formatted.includes('searchStackOverflow') && formatted.includes('无结果')) break

        // 去重合并逻辑
        const lastResult = results[results.length - 1]
        if (lastResult) {
          if (formatted.includes('writeFile') && lastResult.includes('writeFile')) {
            if (formatted.includes('✅')) {
              aiMsg.toolResults = [...results.slice(0, -1), formatted]
              aiMsg._rawToolResults = [...rawResults.slice(0, -1), rawContent]
              break
            }
            if (formatted.includes('❌') && lastResult.includes('❌')) break
          }
          if (formatted.includes('executeCode') && lastResult.includes('executeCode')) {
            if (formatted.includes('✅')) {
              aiMsg.toolResults = [...results.slice(0, -1), formatted]
              aiMsg._rawToolResults = [...rawResults.slice(0, -1), rawContent]
              break
            }
          }
        }

        aiMsg.toolResults = [...results, formatted]
        aiMsg._rawToolResults = [...rawResults, rawContent]

        // 推送 tool_result 到 thinkingSteps（仅前端展示，不落库）
        aiMsg.thinkingSteps.push({
          type: 'tool_result',
          content: summary,     // 用户可读摘要
          detail: detail,       // 原始JSON（可选，折叠展示）
          toolName: event.toolName,
          toolLabel: toolInfo.label,
          toolIcon: toolInfo.icon,
          step: event.step,
          time: now,
          elapsed,
        })
      }
      break

    case 'answer':
      // 只把 answer 内容写入 msg.content（最终会落库）
      aiMsg.content = (aiMsg.content || '') + event.content
      // 推送 answer 到 thinkingSteps（仅前端展示，不落库）
      if (!aiMsg._answerPushed) {
        aiMsg._answerPushed = true
        aiMsg.thinkingSteps.push({
          type: 'answer',
          content: event.content,
          step: event.step,
          time: now,
          elapsed,
        })
      }
      break

    case 'done':
      aiMsg.isStreaming = false
      isStreaming.value = false
      if (currentEventSource) {
        currentEventSource.close()
        currentEventSource = null
      }
      // 通知侧边栏刷新标题（LLM 生成标题需要几秒，延迟刷新）
      setTimeout(() => {
        window.dispatchEvent(new CustomEvent('session-updated'))
      }, 5000)
      break

    case 'error':
      aiMsg.content = (aiMsg.content || '') + '⚠️ ' + event.content
      aiMsg.isStreaming = false
      isStreaming.value = false
      if (currentEventSource) {
        currentEventSource.close()
        currentEventSource = null
      }
      break

    default:
      // 未知类型，忽略
      break
  }
}

// ────────────────────── 格式化工具调用展示 ──────────────────────

const formatToolCall = (content) => {
  const match = content.match(/Tool:\s*(\w+),\s*Args:\s*(\{[\s\S]*\})/)
  if (!match) return content

  const toolName = match[1]
  const argsStr = match[2]

  try {
    const args = JSON.parse(argsStr)

    if (toolName === 'writeFile' && args.filePath && args.content) {
      const ext = args.filePath.split('.').pop().toLowerCase()
      const langMap = {
        py: 'python', js: 'javascript', ts: 'typescript', java: 'java',
        go: 'go', rs: 'rust', cpp: 'cpp', c: 'cpp', sql: 'sql', sh: 'bash',
      }
      const lang = langMap[ext] || ''
      return `**writeFile** → \`${args.filePath}\`\n\n\`\`\`${lang}\n${args.content}\n\`\`\``
    }

    if (toolName === 'executeCode' && args.language && args.code) {
      return `**executeCode** (${args.language})\n\n\`\`\`${args.language}\n${args.code}\n\`\`\``
    }

    if (toolName === 'readFile') {
      return `**readFile** → \`${args.filePath || ''}\``
    }

    if (toolName === 'searchStackOverflow') {
      return `**searchStackOverflow** → \`${args.query || ''}\``
    }

    if (toolName === 'doTerminate') {
      return `**doTerminate** — 任务结束`
    }

    return `**${toolName}**\n\n\`\`\`json\n${argsStr}\n\`\`\``
  } catch (e) {
    return content
  }
}

// ────────────────────── 格式化工具执行结果 ──────────────────────

const formatToolResult = (content) => {
  if (!content) return content

  // 尝试匹配 "Tool xxx result: {json}" 格式
  const match = content.match(/Tool\s+(\w+)\s+result:\s*(\{[\s\S]*\})/)
  if (!match) {
    // 尝试直接解析整段为 JSON
    try {
      const direct = JSON.parse(content)
      return formatParsedToolResult(direct, 'unknown', content)
    } catch (e) {
      return content
    }
  }

  const toolName = match[1]
  const resultStr = match[2]

  try {
    const result = JSON.parse(resultStr)
    return formatParsedToolResult(result, toolName, content)
  } catch (e) {
    // JSON 解析失败，降级显示原始文本
    console.warn('[ToolResult] JSON parse failed for tool:', toolName, e)
    return content
  }
}

// 从已解析的 JSON 对象格式化工具结果（友好中文提示）
const formatParsedToolResult = (result, toolName, fallback) => {
  try {
    if (toolName === 'writeFile') {
      return result.success
        ? `✅ 文件写入成功｜路径：${result.filePath || '未知'}，共 ${result.linesWritten || 0} 行`
        : `❌ 文件写入失败｜${result.message || '未知错误'}`
    }

    if (toolName === 'searchPapers') {
      const count = result.totalFound || (result.results ? result.results.length : 0)
      let md = count > 0
        ? `📚 论文检索完成｜命中 ${count} 篇`
        : `📚 论文检索完成｜未找到相关论文`
      if (result.results && result.results.length > 0) {
        md += '\n\n'
        result.results.slice(0, 5).forEach((r, i) => {
          const title = r.title || r.name || '未知标题'
          const year = r.year ? ` (${r.year})` : ''
          md += `${i + 1}. ${title}${year}\n`
        })
        if (result.results.length > 5) {
          md += `... 共 ${result.results.length} 篇\n`
        }
      }
      return md
    }

    if (toolName === 'searchKnowledgeBase') {
      const count = result.results ? result.results.length : (result.count || 0)
      let md = count > 0
        ? `📖 知识库检索｜召回 ${count} 条片段`
        : `📖 知识库检索｜未找到相关文献`
      if (result.results && result.results.length > 0) {
        md += '\n\n'
        result.results.slice(0, 5).forEach((r, i) => {
          const title = r.title || r.fileName || '未知文献'
          md += `${i + 1}. ${title}\n`
        })
      }
      return md
    }

    if (toolName === 'executeCode') {
      const exitCode = result.exitCode
      const time = result.executionTime || 0
      const status = exitCode === 0 ? '✅ 代码执行成功' : '❌ 代码执行失败'
      let md = `⚡ ${status}｜耗时 ${time}ms｜退出码 ${exitCode}`
      if (exitCode === 0 && result.stdout && result.stdout.trim()) {
        md += `\n\n\`\`\`\n${result.stdout.trim()}\n\`\`\``
      } else if (exitCode !== 0) {
        if (result.stdout && result.stdout.trim()) {
          const traceMatch = result.stdout.match(/(Error|Exception)[:\s].*/g)
          if (traceMatch) {
            md += `\n\n\`\`\`\n${traceMatch.join('\n')}\n\`\`\``
          } else {
            const lastLines = result.stdout.split('\n').filter(l => l.trim()).slice(-3).join('\n')
            md += `\n\n\`\`\`\n${lastLines}\n\`\`\``
          }
        }
        if (result.stderr && result.stderr.trim() && result.stderr !== `Exit code: ${exitCode}`) {
          md += `\n\n> ${result.stderr.trim()}`
        }
      }
      return md
    }

    if (toolName === 'readFile') {
      if (!result.success) {
        return `❌ 文件读取失败｜${result.message || '未知错误'}`
      }
      return `📂 文件读取成功｜${result.filePath || '未知'}，共 ${result.totalLines || 0} 行`
    }

    if (toolName === 'searchStackOverflow') {
      const results = result.results || []
      if (results.length === 0) {
        return `🔍 Stack Overflow 搜索｜无结果`
      }
      let md = `🔍 Stack Overflow 搜索｜找到 ${result.totalFound || results.length} 条\n\n`
      results.slice(0, 3).forEach((r, i) => {
        md += `${i + 1}. [${r.title}](${r.url})\n`
      })
      return md
    }

    if (toolName === 'parsePDF') {
      return result.success
        ? `📄 PDF 解析成功｜${result.pageCount || 0} 页`
        : `❌ PDF 解析失败｜${result.message || '未知错误'}`
    }

    if (toolName === 'generateReport') {
      return result.success ? '📝 报告生成成功' : `❌ 报告生成失败｜${result.message || '未知错误'}`
    }

    if (toolName === 'doTerminate') {
      return `🏁 任务结束｜${result.message || '完成'}`
    }

    // 未知工具：格式化缩进 JSON 展示
    try {
      return `**${toolName}**\n\n\`\`\`json\n${JSON.stringify(result, null, 2)}\n\`\`\``
    } catch (e) {
      return fallback || ''
    }
  } catch (e) {
    console.warn('[ToolResult] formatParsedToolResult error:', e)
    return fallback || ''
  }
}

// ────────────────────── 其他操作 ──────────────────────

// 停止生成（增强版：关闭 EventSource + 设置标志位 + 保留已有 answer 片段）
const handleStop = () => {
  // ① 关闭 EventSource SSE 连接（后端会收到 doOnCancel 回调，设置 agent.cancelled=true）
  if (currentEventSource) {
    currentEventSource.close()
    currentEventSource = null
  }
  // ② 设置标志位停止接收后续事件
  isStreaming.value = false
  // ③ 保留已有 answer 片段，不清空聊天窗口内容
  const lastMsg = messages.value[messages.value.length - 1]
  if (lastMsg && lastMsg.isStreaming) {
    lastMsg.isStreaming = false
    // 如果已有 answer 片段，追加「已停止」提示
    if (lastMsg.content && lastMsg.content.trim()) {
      lastMsg.content += '\n\n---\n*⏹ 已停止生成*'
    }
  }
}

// 新建对话（立即创建数据库 session 记录）
const handleNewChat = async () => {
  messages.value = []
  sessionId.value = ''
  chatId.value = `chat-${Date.now()}`
  hasAutoTitled = false
  try {
    const res = await createSession(currentAgent.value.agentType || 'smart_assistant', '新对话')
    sessionId.value = res.data.sessionId
    router.replace({ query: { session: sessionId.value } })
    // 通知侧边栏刷新
    window.dispatchEvent(new CustomEvent('session-updated'))
  } catch (e) {
    console.error('Failed to create new session:', e)
    router.replace({ query: {} })
  }
}

// 切换智能体时重置
watch(() => route.params.agentType, (newType, oldType) => {
  if (newType && newType !== oldType) {
    messages.value = []
    sessionId.value = ''
    chatId.value = `chat-${Date.now()}`
    hasAutoTitled = false
    if (currentEventSource) {
      currentEventSource.close()
      currentEventSource = null
    }
    isStreaming.value = false
  }
})

// 监听 route.query.session 变化
watch(() => route.query.session, (newSessionId) => {
  if (newSessionId && newSessionId !== sessionId.value) {
    sessionId.value = newSessionId
    loadSessionMessages(newSessionId)
  } else if (!newSessionId && sessionId.value) {
    sessionId.value = ''
    messages.value = []
    hasAutoTitled = false
  }
})

// 处理 URL 中的快速提问参数
onMounted(() => {
  initSessionFromRoute()
  if (route.query.q) {
    handleSend(route.query.q)
  }
})

// 组件卸载时关闭 EventSource
onUnmounted(() => {
  if (currentEventSource) {
    currentEventSource.close()
    currentEventSource = null
  }
})
</script>

<template>
  <div class="chat-view">
    <!-- 头部信息栏 -->
    <header class="chat-view__header">
      <div class="chat-view__agent-info">
        <span
          class="agent-badge"
          :style="{
            color: currentAgent.color,
            backgroundColor: currentAgent.bgColor,
          }"
        >
          {{ currentAgent.icon }}
        </span>
        <span class="agent-name">{{ currentAgent.label }}</span>
        <!-- 路由来源标签：智能助手路由时显示「由XX回答」 -->
        <span
          v-if="routeLabel"
          class="route-source-badge"
        >
          由{{ routeLabel }}回答
        </span>
      </div>
      <div class="chat-view__actions">
        <button class="action-btn" title="新建对话" @click="handleNewChat">
          <span>+</span>
        </button>
      </div>
    </header>

    <!-- 对话窗口 -->
    <ChatWindow
      :messages="messages"
      :agent-config="currentAgent"
      :is-streaming="isStreaming"
    />

    <!-- 输入区域 -->
    <ChatInput
      :is-streaming="isStreaming"
      :show-upload="!!currentAgent.acceptFiles"
      :accept-files="currentAgent.acceptFiles || ''"
      @send="handleSend"
      @stop="handleStop"
    />
  </div>
</template>

<style scoped>
.chat-view {
  flex: 1;
  display: flex;
  flex-direction: column;
  height: 100%;
  overflow: hidden;
}

/* ── 头部 ── */
.chat-view__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: var(--space-3) var(--space-6);
  height: var(--header-height);
  border-bottom: 1px solid var(--color-border-light);
  background: var(--color-bg-surface);
  flex-shrink: 0;
}

.chat-view__agent-info {
  display: flex;
  align-items: center;
  gap: var(--space-3);
}

.agent-badge {
  width: 28px;
  height: 28px;
  border-radius: var(--radius-md);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: var(--text-md);
}

.agent-name {
  font-size: var(--text-md);
  font-weight: var(--font-semibold);
  color: var(--color-text-primary);
}

.route-source-badge {
  font-size: var(--text-xs);
  font-weight: var(--font-medium);
  color: var(--color-primary);
  background: var(--color-primary-bg, rgba(99, 102, 241, 0.08));
  padding: 2px 8px;
  border-radius: var(--radius-lg);
  white-space: nowrap;
}

.chat-view__actions {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.action-btn {
  width: 32px;
  height: 32px;
  border-radius: var(--radius-md);
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--color-text-tertiary);
  transition: all var(--duration-fast) var(--ease-default);
}

.action-btn:hover {
  background: var(--color-bg-hover);
  color: var(--color-text-primary);
}
</style>
