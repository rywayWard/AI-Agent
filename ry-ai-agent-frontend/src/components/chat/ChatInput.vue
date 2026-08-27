<!-- src/components/chat/ChatInput.vue -->
<!-- Notion/LifeOS 风格输入框：自适应高度 + 发送/停止按钮 + 文件上传 + 快捷键 -->
<script setup>
import { ref, nextTick } from 'vue'
import axios from 'axios'
// 直接读 localStorage，避开 @/utils/auth 的模块缓存
const readToken = () => {
  try { return localStorage.getItem('ry_ai_token') || '' } catch { return '' }
}

const props = defineProps({
  isStreaming: {
    type: Boolean,
    default: false,
  },
  placeholder: {
    type: String,
    default: '输入你的问题...',
  },
  /** 是否显示文件上传按钮 */
  showUpload: {
    type: Boolean,
    default: false,
  },
  /** 允许上传的文件类型（如 '.pdf' 或 '.py,.js,.java'） */
  acceptFiles: {
    type: String,
    default: '',
  },
})

const emit = defineEmits(['send', 'stop', 'upload'])

const inputText = ref('')
const textareaRef = ref(null)
const fileInputRef = ref(null)
// 已选文件（上传成功后包含 filePath/sourceName 元数据）
const selectedFiles = ref([])
const isUploading = ref(false)
const uploadError = ref('')

// 自适应高度
const adjustHeight = async () => {
  await nextTick()
  const el = textareaRef.value
  if (!el) return
  el.style.height = 'auto'
  el.style.height = Math.min(el.scrollHeight, 160) + 'px'
}

// 发送
const handleSend = () => {
  const text = inputText.value.trim()
  if (!text || props.isStreaming || isUploading.value) return
  // 把已选文件元数据传给父组件
  emit('send', text, selectedFiles.value.map(f => ({
    name: f.name,
    content: f.content || '',
    filePath: f.filePath || '',
    sourceName: f.sourceName || f.name || '',
  })))
  selectedFiles.value = []
  uploadError.value = ''
  inputText.value = ''
  nextTick(() => {
    if (textareaRef.value) {
      textareaRef.value.style.height = 'auto'
    }
  })
}

// 键盘事件
const handleKeydown = (e) => {
  if (e.key === 'Enter' && !e.shiftKey) {
    e.preventDefault()
    handleSend()
  }
}

// 停止生成
const handleStop = () => {
  emit('stop')
}

// 文件选择：PDF 走后端上传，代码文件同步读取内容
const handleFileSelect = async (e) => {
  const files = Array.from(e.target.files)
  if (files.length === 0) return

  isUploading.value = true
  uploadError.value = ''

  for (const file of files) {
    try {
      if (file.name.toLowerCase().endsWith('.pdf')) {
        // PDF 文件：上传到后端 /api/workspace/upload
        const formData = new FormData()
        formData.append('file', file)

        const apiBase = import.meta.env.PROD ? '/api' : 'http://localhost:8123/api'
        const token = readToken()
        console.log('[upload] token prefix:', token.slice(0, 30))
        const res = await axios.post(`${apiBase}/workspace/upload`, formData, {
          headers: token ? { 'Authorization': 'Bearer ' + token } : {},
          timeout: 120000,
        })

        if (res.data && res.data.success) {
          selectedFiles.value.push({
            name: file.name,
            content: `[已上传PDF: ${file.name}]`,
            filePath: res.data.filePath,
            sourceName: res.data.fileName,
          })
        } else {
          const errMsg = res.data?.message || '上传失败'
          uploadError.value = errMsg
          console.error('PDF上传失败:', errMsg)
        }
      } else {
        // 代码文件：同步读取内容
        const text = await file.text()
        selectedFiles.value.push({ name: file.name, content: text })
      }
    } catch (err) {
      const errMsg = err.response?.data?.message || err.message || '上传失败'
      uploadError.value = errMsg
      console.error('文件处理失败:', file.name, err)
    }
  }

  isUploading.value = false

  // PDF 已通过 /api/workspace/upload 上传并写入 selectedFiles（含 filePath/sourceName 元数据），
  // 父组件的 handleSend 会读取 selectedFiles 并通过 attachments 字段传给后端，无需再次上传。
  // 清空 input 以便重复选择同一文件
  e.target.value = ''
}

// 移除已选文件
const removeFile = (index) => {
  selectedFiles.value.splice(index, 1)
  uploadError.value = ''
}

// 关闭上传错误提示
const dismissUploadError = () => {
  uploadError.value = ''
}
</script>

<template>
  <div class="chat-input">
    <!-- 已选文件列表 -->
    <div v-if="selectedFiles.length > 0" class="chat-input__files">
      <div v-for="(f, i) in selectedFiles" :key="i" class="file-chip">
        <span class="file-chip__icon">📄</span>
        <span class="file-chip__name">{{ f.name }}</span>
        <button class="file-chip__remove" @click="removeFile(i)">✕</button>
      </div>
    </div>

    <!-- 上传失败提示 -->
    <div v-if="uploadError" class="chat-input__upload-error">
      <span>⚠️ 上传失败：{{ uploadError }}</span>
      <button class="error-dismiss" @click="dismissUploadError">✕</button>
    </div>

    <div class="chat-input__wrapper">
      <!-- 文件上传按钮 -->
      <button
        v-if="showUpload && !isStreaming"
        class="chat-input__btn chat-input__btn--upload"
        :class="{ 'is-uploading': isUploading }"
        :disabled="isUploading"
        :title="isUploading ? '上传中...' : '上传PDF文件'"
        @click="!isUploading && fileInputRef?.click()"
      >
        <span v-if="isUploading" class="upload-spinner">⏳</span>
        <span v-else class="upload-icon">📎</span>
      </button>
      <input
        ref="fileInputRef"
        type="file"
        multiple
        :accept="acceptFiles"
        style="display:none"
        @change="handleFileSelect"
      />

      <textarea
        ref="textareaRef"
        v-model="inputText"
        class="chat-input__textarea"
        :placeholder="placeholder"
        :disabled="isStreaming || isUploading"
        rows="1"
        @input="adjustHeight"
        @keydown="handleKeydown"
      />
      <div class="chat-input__actions">
        <button
          v-if="isStreaming"
          class="chat-input__btn chat-input__btn--stop"
          title="停止生成"
          @click="handleStop"
        >
          <span class="stop-icon">■</span>
        </button>
        <button
          v-else
          class="chat-input__btn chat-input__btn--send"
          :disabled="!inputText.trim() || isUploading"
          title="发送消息"
          @click="handleSend"
        >
          <span class="send-icon">↑</span>
        </button>
      </div>
    </div>
    <div class="chat-input__hint">
      <span>Enter 发送 · Shift+Enter 换行<span v-if="showUpload"> · 📎 上传文件</span></span>
    </div>
  </div>
</template>

<style scoped>
.chat-input {
  flex-shrink: 0;
  padding: var(--space-3) var(--space-6) var(--space-4);
  background: var(--color-bg-page);
  border-top: 1px solid var(--color-border-light);
}

/* ── 已上传文件列表 ── */
.chat-input__files {
  max-width: 780px;
  margin: 0 auto var(--space-2);
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.file-chip {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  padding: 4px 8px;
  border-radius: var(--radius-sm);
  background: var(--color-primary-bg, #eef2ff);
  border: 1px solid var(--color-primary-light, #c7d2fe);
  font-size: var(--text-xs);
  color: var(--color-primary);
}

.file-chip__icon { font-size: var(--text-sm); }
.file-chip__name { max-width: 150px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.file-chip__remove {
  background: none;
  border: none;
  color: var(--color-primary);
  cursor: pointer;
  font-size: var(--text-xs);
  padding: 0 2px;
  opacity: 0.6;
}
.file-chip__remove:hover { opacity: 1; }

.chat-input__wrapper {
  max-width: 780px;
  margin: 0 auto;
  display: flex;
  align-items: flex-end;
  gap: var(--space-2);
  background: var(--color-bg-surface);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  padding: var(--space-3) var(--space-3) var(--space-3) var(--space-3);
  transition: all var(--duration-fast) var(--ease-default);
  box-shadow: var(--shadow-xs);
}

.chat-input__wrapper:focus-within {
  border-color: var(--color-border-focus);
  box-shadow: var(--shadow-sm), 0 0 0 3px var(--color-primary-bg);
}

.chat-input__textarea {
  flex: 1;
  border: none;
  background: transparent;
  resize: none;
  font-size: var(--text-base);
  line-height: var(--leading-normal);
  color: var(--color-text-primary);
  padding: var(--space-1) 0;
  max-height: 160px;
  overflow-y: auto;
}

.chat-input__textarea::placeholder { color: var(--color-text-disabled); }
.chat-input__textarea:disabled { opacity: 0.6; }
.chat-input__textarea::-webkit-scrollbar { width: 4px; }
.chat-input__textarea::-webkit-scrollbar-thumb { background-color: var(--color-border); border-radius: var(--radius-full); }

/* ── 按钮 ── */
.chat-input__actions { flex-shrink: 0; display: flex; align-items: center; }

.chat-input__btn {
  width: 36px;
  height: 36px;
  border-radius: var(--radius-md);
  display: flex;
  align-items: center;
  justify-content: center;
  transition: all var(--duration-fast) var(--ease-default);
  flex-shrink: 0;
}

.chat-input__btn--upload {
  background: transparent;
  color: var(--color-text-tertiary);
  border: 1px solid var(--color-border-light);
}
.chat-input__btn--upload:hover:not(:disabled) {
  background: var(--color-bg-hover);
  color: var(--color-primary);
  border-color: var(--color-primary);
}
.chat-input__btn--upload.is-uploading {
  opacity: 0.6;
  cursor: wait;
}
.chat-input__btn--upload:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}
.upload-icon { font-size: var(--text-md); }
.upload-spinner { font-size: var(--text-md); animation: spin 1s linear infinite; }

@keyframes spin { from { transform: rotate(0deg); } to { transform: rotate(360deg); } }

/* ── 上传错误提示 ── */
.chat-input__upload-error {
  max-width: 780px;
  margin: 0 auto var(--space-2);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  padding: 6px 12px;
  border-radius: var(--radius-sm);
  background: var(--color-danger-bg, #fef2f2);
  border: 1px solid var(--color-danger-light, #fecaca);
  font-size: var(--text-xs);
  color: var(--color-danger, #ef4444);
}
.error-dismiss {
  background: none;
  border: none;
  color: var(--color-danger);
  cursor: pointer;
  font-size: var(--text-xs);
  padding: 0 2px;
  opacity: 0.6;
}
.error-dismiss:hover { opacity: 1; }

.chat-input__btn--send { background: var(--color-primary); color: var(--color-text-inverse); }
.chat-input__btn--send:hover:not(:disabled) { background: var(--color-primary-dark); }
.chat-input__btn--send:disabled { opacity: 0.4; cursor: not-allowed; }

.chat-input__btn--stop { background: var(--color-danger-bg); color: var(--color-danger); }
.chat-input__btn--stop:hover { background: var(--color-danger); color: var(--color-text-inverse); }

.send-icon { font-size: var(--text-lg); font-weight: var(--font-semibold); line-height: 1; }
.stop-icon { font-size: var(--text-sm); line-height: 1; }

/* ── 提示 ── */
.chat-input__hint {
  max-width: 780px;
  margin: var(--space-2) auto 0;
  text-align: center;
  font-size: var(--text-xs);
  color: var(--color-text-disabled);
}

/* ── 响应式 ── */
@media (max-width: 768px) {
  .chat-input { padding: var(--space-3) var(--space-4); }
}
</style>
