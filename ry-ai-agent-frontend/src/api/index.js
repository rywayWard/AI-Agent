import axios from 'axios'

// 根据环境变量设置 API 基础 URL
const API_BASE_URL = process.env.NODE_ENV === 'production' 
 ? '/api' // 生产环境使用相对路径，适用于前后端部署在同一域名下
 : 'http://localhost:8123/api' // 开发环境指向本地后端服务

// 创建axios实例
const request = axios.create({
  baseURL: API_BASE_URL,
  timeout: 60000
})

// 封装SSE连接（GET 方式，使用 EventSource）
export const connectSSE = (url, params, onMessage, onError) => {
  // 构建带参数的URL
  const queryString = Object.keys(params)
    .filter(key => params[key] !== undefined && params[key] !== null && params[key] !== '')
    .map(key => `${encodeURIComponent(key)}=${encodeURIComponent(params[key])}`)
    .join('&')
  
  const fullUrl = `${API_BASE_URL}${url}?${queryString}`
  
  // 创建EventSource
  const eventSource = new EventSource(fullUrl)
  
  eventSource.onmessage = event => {
    let data = event.data
    
    // 检查是否是特殊标记
    if (data === '[DONE]') {
      if (onMessage) onMessage('[DONE]')
    } else {
      // 处理普通消息
      if (onMessage) onMessage(data)
    }
  }
  
  eventSource.onerror = error => {
    if (onError) onError(error)
    eventSource.close()
  }
  
  // 返回eventSource实例，以便后续可以关闭连接
  return eventSource
}

// 封装SSE连接（POST 方式，使用 fetch + ReadableStream，支持请求体）
export const connectSSEPost = (url, body, onMessage, onError) => {
  const fullUrl = `${API_BASE_URL}${url}`

  const controller = new AbortController()

  // 返回一个兼容 EventSource 接口的对象（支持 close()）
  const sseHandle = {
    _controller: controller,
    _reader: null,
    close() {
      controller.abort()
      if (this._reader) {
        this._reader.cancel().catch(() => {})
      }
    }
  }

  fetch(fullUrl, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'Accept': 'text/event-stream',
    },
    body: JSON.stringify(body),
    signal: controller.signal,
  })
    .then(response => {
      if (!response.ok) {
        throw new Error(`HTTP ${response.status}: ${response.statusText}`)
      }

      const reader = response.body.getReader()
      sseHandle._reader = reader
      const decoder = new TextDecoder()
      let buffer = ''

      const processChunk = () => {
        reader.read().then(({ done, value }) => {
          if (done) {
            // 流结束
            return
          }

          buffer += decoder.decode(value, { stream: true })

          // 按 SSE 协议解析：双换行分隔事件
          const events = buffer.split('\n\n')
          buffer = events.pop() // 最后一部分可能不完整，保留

          for (const eventText of events) {
            if (!eventText.trim()) continue
            for (const line of eventText.split('\n')) {
              if (line.startsWith('data:')) {
                const data = line.substring(5).trim()
                if (data && onMessage) {
                  onMessage(data)
                }
              }
            }
          }

          processChunk()
        }).catch(err => {
          if (err.name !== 'AbortError' && onError) {
            onError(err)
          }
        })
      }

      processChunk()
    })
    .catch(err => {
      if (err.name !== 'AbortError' && onError) {
        onError(err)
      }
    })

  return sseHandle
}

// ==================== 会话管理接口 ====================

// 获取会话列表（按 agentType 分组）
export const listSessions = (agentType) => {
  return request.get('/session/list', { params: { agentType } })
}

// 获取会话消息列表
export const getSessionMessages = (sessionId) => {
  return request.get(`/session/${sessionId}/messages`)
}

// 创建新会话
export const createSession = (agentType, title = '新对话') => {
  return request.post('/session/create', { agentType, title })
}

// 更新会话标题
export const updateSessionTitle = (sessionId, title) => {
  return request.put(`/session/${sessionId}/title`, { title })
}

// 删除会话（软删除）
export const deleteSession = (sessionId) => {
  return request.delete(`/session/${sessionId}`)
}

// ==================== AI 对话接口 ====================

// AI恋爱大师聊天
export const chatWithLoveApp = (message, chatId, sessionId) => {
  return connectSSE('/ai/love_app/chat/sse', { message, chatId, sessionId })
}

// AI超级智能体聊天
export const chatWithManus = (message) => {
  return connectSSE('/ai/manus/chat', { message })
}

// 学术研究员聊天
export const chatWithScholar = (message, sessionId) => {
  return connectSSE('/agent/academic/chat/sse', { message, sessionId })
}

// 代码工匠聊天
export const chatWithCodeCraftsman = (message, sessionId) => {
  return connectSSE('/agent/code/chat/sse', { message, sessionId })
}

// 学术研究员：上传论文PDF
export const uploadAcademicPDF = (file) => {
  const formData = new FormData()
  formData.append('file', file)
  return request.post('/agent/academic/upload', formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 60000,
  })
}

// 代码工匠：上传代码文件
export const uploadCodeFile = (file) => {
  const formData = new FormData()
  formData.append('file', file)
  return request.post('/agent/code/upload', formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 30000,
  })
}

export default {
  listSessions,
  getSessionMessages,
  createSession,
  updateSessionTitle,
  deleteSession,
  chatWithLoveApp,
  chatWithManus,
  chatWithScholar,
  chatWithCodeCraftsman,
  uploadAcademicPDF,
  uploadCodeFile,
  connectSSEPost,
}
