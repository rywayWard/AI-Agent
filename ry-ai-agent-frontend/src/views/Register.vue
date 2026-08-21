<template>
  <div class="login-container">
    <div class="login-card">
      <div class="login-header">
        <div class="logo">⚡</div>
        <h1>豆角 AI</h1>
        <p class="subtitle">创建新账号</p>
      </div>

      <form class="login-form" @submit.prevent="handleRegister">
        <div class="form-item">
          <input
            v-model="form.username"
            type="text"
            placeholder="用户名（3-20位，字母数字下划线中文）"
            class="form-input"
            autocomplete="username"
            :disabled="loading"
          />
        </div>

        <div class="form-item">
          <input
            v-model="form.password"
            type="password"
            placeholder="密码（至少6位）"
            class="form-input"
            autocomplete="new-password"
            :disabled="loading"
          />
        </div>

        <div class="form-item">
          <input
            v-model="form.confirmPassword"
            type="password"
            placeholder="确认密码"
            class="form-input"
            autocomplete="new-password"
            :disabled="loading"
          />
        </div>

        <div v-if="errorMsg" class="error-msg">{{ errorMsg }}</div>

        <button type="submit" class="login-btn" :disabled="loading">
          <span v-if="loading" class="spinner"></span>
          <span>{{ loading ? '注册中...' : '注册' }}</span>
        </button>
      </form>

      <div class="login-footer">
        <p class="hint">已有账号？<router-link :to="{ name: 'login' }" class="link">返回登录</router-link></p>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive } from 'vue'
import { useRouter } from 'vue-router'
import { register as apiRegister } from '@/api'
import { setToken, setUserId } from '@/utils/auth'

const router = useRouter()
const loading = ref(false)
const errorMsg = ref('')

const form = reactive({
  username: '',
  password: '',
  confirmPassword: '',
})

const handleRegister = async () => {
  if (loading.value) return
  if (!form.username.trim() || !form.password || !form.confirmPassword) {
    errorMsg.value = '请填写所有字段'
    return
  }
  if (form.password !== form.confirmPassword) {
    errorMsg.value = '两次密码不一致'
    return
  }
  if (form.password.length < 6) {
    errorMsg.value = '密码至少6位'
    return
  }

  loading.value = true
  errorMsg.value = ''
  try {
    const res = await apiRegister(form.username.trim(), form.password)
    const data = res.data || res
    setToken(data.token)
    setUserId(data.userId)
    router.replace({ name: 'home' })
  } catch (err) {
    const data = err?.response?.data
    if (data?.message) {
      errorMsg.value = data.message
    } else {
      errorMsg.value = '注册失败，请重试'
    }
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-container {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #f5f7fa 0%, #e8ecf3 100%);
  padding: 20px;
}

.login-card {
  width: 100%;
  max-width: 400px;
  padding: 40px;
  background: #ffffff;
  border-radius: 12px;
  box-shadow: 0 4px 24px rgba(0, 0, 0, 0.08);
}

.login-header {
  text-align: center;
  margin-bottom: 32px;
}

.logo {
  font-size: 48px;
  margin-bottom: 8px;
}

.login-header h1 {
  font-size: 24px;
  font-weight: 600;
  color: #1a1a1a;
  margin: 0 0 4px 0;
}

.subtitle {
  color: #8a8a8a;
  font-size: 14px;
  margin: 0;
}

.login-form {
  margin-top: 24px;
}

.form-item {
  margin-bottom: 16px;
}

.form-input {
  width: 100%;
  height: 44px;
  padding: 0 16px;
  font-size: 14px;
  color: #1a1a1a;
  background: #f5f7fa;
  border: 1px solid transparent;
  border-radius: 8px;
  outline: none;
  transition: all 0.2s;
  box-sizing: border-box;
}

.form-input:focus {
  background: #ffffff;
  border-color: #667eea;
  box-shadow: 0 0 0 3px rgba(102, 126, 234, 0.1);
}

.form-input:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.error-msg {
  color: #f56c6c;
  font-size: 13px;
  padding: 8px 12px;
  background: #fef0f0;
  border-radius: 6px;
  border: 1px solid #fde2e2;
  margin-bottom: 12px;
}

.login-btn {
  width: 100%;
  height: 44px;
  font-size: 15px;
  font-weight: 500;
  color: #ffffff;
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
  border: none;
  border-radius: 8px;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  transition: all 0.2s;
  margin-top: 8px;
}

.login-btn:hover:not(:disabled) {
  transform: translateY(-1px);
  box-shadow: 0 4px 12px rgba(102, 126, 234, 0.3);
}

.login-btn:disabled {
  opacity: 0.7;
  cursor: not-allowed;
}

.spinner {
  width: 14px;
  height: 14px;
  border: 2px solid rgba(255, 255, 255, 0.3);
  border-top-color: #ffffff;
  border-radius: 50%;
  animation: spin 0.8s linear infinite;
}

@keyframes spin {
  to { transform: rotate(360deg); }
}

.login-footer {
  margin-top: 24px;
  text-align: center;
}

.hint {
  font-size: 13px;
  color: #999;
  margin: 0;
}

.link {
  color: #667eea;
  text-decoration: none;
}

.link:hover {
  text-decoration: underline;
}
</style>
