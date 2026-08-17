// 【修改】src/router/index.js
// Notion/LifeOS 风格路由：嵌套布局路由 + 通用对话页参数化
import { createRouter, createWebHistory } from 'vue-router'

// 布局
const AppLayout = () => import('@/layouts/AppLayout.vue')

// 页面
const HomeView = () => import('@/views/HomeView.vue')
const ChatView = () => import('@/views/ChatView.vue')
const SettingsView = () => import('@/views/SettingsView.vue')

const routes = [
  {
    path: '/',
    component: AppLayout,
    children: [
      {
        path: '',
        name: 'home',
        component: HomeView,
        meta: {
          title: '星云AI - 首页',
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

// 全局导航守卫：动态设置页面标题
router.beforeEach((to) => {
  const baseTitle = '星云AI'
  if (to.meta.title) {
    document.title = `${to.meta.title} - ${baseTitle}`
  } else {
    document.title = baseTitle
  }
})

export default router
