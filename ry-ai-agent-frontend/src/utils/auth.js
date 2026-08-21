// JWT 认证工具：localStorage 存储 + 内存缓存
// 双重存储：localStorage 用于持久化，模块变量用于快速访问

const TOKEN_KEY = 'ry_ai_token'
const USER_ID_KEY = 'ry_ai_user_id'
const USER_ROLE_KEY = 'ry_ai_user_role'

// 内存缓存，避免每次都读 localStorage
let _tokenCache = null
let _userIdCache = null
let _userRoleCache = null

// 启动时从 localStorage 读一次
try {
  _tokenCache = localStorage.getItem(TOKEN_KEY) || null
  _userIdCache = localStorage.getItem(USER_ID_KEY) || null
  _userRoleCache = localStorage.getItem(USER_ROLE_KEY) || null
} catch (e) {
  _tokenCache = null
  _userIdCache = null
  _userRoleCache = null
}

export function getToken() {
  return _tokenCache
}

export function setToken(token) {
  _tokenCache = token
  try {
    if (token) {
      localStorage.setItem(TOKEN_KEY, token)
    } else {
      localStorage.removeItem(TOKEN_KEY)
    }
  } catch (e) {
    // ignore
  }
}

export function getUserId() {
  return _userIdCache
}

export function setUserId(userId) {
  _userIdCache = userId
  try {
    if (userId) {
      localStorage.setItem(USER_ID_KEY, userId)
    } else {
      localStorage.removeItem(USER_ID_KEY)
    }
  } catch (e) {
    // ignore
  }
}

export function getUserRole() {
  return _userRoleCache || 'USER'
}

export function setUserRole(role) {
  _userRoleCache = role
  try {
    if (role) {
      localStorage.setItem(USER_ROLE_KEY, role)
    } else {
      localStorage.removeItem(USER_ROLE_KEY)
    }
  } catch (e) {
    // ignore
  }
}

export function clearAuth() {
  _tokenCache = null
  _userIdCache = null
  _userRoleCache = null
  try {
    localStorage.removeItem(TOKEN_KEY)
    localStorage.removeItem(USER_ID_KEY)
    localStorage.removeItem(USER_ROLE_KEY)
  } catch (e) {
    // ignore
  }
}

export function isAuthenticated() {
  return !!_tokenCache
}
