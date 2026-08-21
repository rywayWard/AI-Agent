// 【修改】src/router/index.js
// Notion/LifeOS 风格路由：嵌套布局路由 + 通用对话页参数化 + JWT 认证守卫
import { createRouter, createWebHistory } from 'vue-router'
import { isAuthenticated } from '@/utils/auth'

// 布局
const AppLayout = () => import('@/layouts/AppLayout.vue')

// 页面
const HomeView = () => import('@/views/HomeView.vue')
const ChatView = () => import('@/views/ChatView.vue')
const SettingsView = () => import('@/views/SettingsView.vue')
const LoginView = () => import('@/views/Login.vue')
const RegisterView = () => import('@/views/Register.vue')

const routes = [
  // 登录页（无侧边栏布局）
  {
    path: '/login',
    name: 'login',
    component: LoginView,
    meta: { title: '登录' },
  },
  // 注册页（无侧边栏布局）
  {
    path: '/register',
    name: 'register',
    component: RegisterView,
    meta: { title: '注册' },
  },
  {
    path: '/',
    component: AppLayout,
    children: [
      {
        path: '',
        name: 'home',
        component: HomeView,
        meta: {
          title: '首页',
          sidebarSection: 'home',
        },
      },
      {
        path: 'chat/:agentType',
        name: 'chat',
        component: ChatView,
        props: true,
        meta: {
          title: '对话',
          sidebarSection: 'chat',
        },
        beforeEnter: (to) => {
          const allowed = ['smart-assistant', 'love-master', 'code-craftsman', 'scholar', 'super-agent']
          if (!allowed.includes(to.params.agentType)) {
            return { name: 'home' }
          }
        },
      },
      {
        path: 'settings',
        name: 'settings',
        component: SettingsView,
        meta: {
          title: '设置',
          sidebarSection: 'settings',
        },
      },
    ],
  },
  // 404 兜底
  {
    path: '/:pathMatch(.*)*',
    redirect: '/',
  },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
})

// 全局导航守卫：动态设置页面标题 + JWT 认证检查
router.beforeEach((to) => {
  // 设置标题
  const baseTitle = '豆角 AI'
  if (to.meta.title) {
    document.title = `${to.meta.title} - ${baseTitle}`
  } else {
    document.title = baseTitle
  }

  // 登录页直接放行
  if (to.name === 'login' || to.name === 'register') {
    // 已登录用户访问 /login 或 /register 时直接跳首页
    if (isAuthenticated()) {
      return { name: 'home' }
    }
    return true
  }

  // 其他页面：未认证则跳登录页
  if (!isAuthenticated()) {
    return {
      name: 'login',
      query: { redirect: to.fullPath },
    }
  }
})

export default router
