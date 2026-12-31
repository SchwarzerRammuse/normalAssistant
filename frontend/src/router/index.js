import { createRouter, createWebHistory } from 'vue-router'
import { auth, authState, isAdmin } from '../stores/auth.js'

const routes = [
  {
    path: '/login',
    name: 'login',
    component: () => import('../views/LoginView.vue'),
    meta: { public: true }
  },
  {
    path: '/register',
    name: 'register',
    component: () => import('../views/RegisterView.vue'),
    meta: { public: true }
  },
  {
    path: '/chat/:conversationId?',
    name: 'chat',
    component: () => import('../views/ChatView.vue'),
    meta: { requiresAuth: true }
  },
  {
    path: '/manage',
    component: () => import('../layouts/ManageLayout.vue'),
    meta: { requiresAuth: true, requiresAdmin: true },
    children: [
      { path: '', redirect: { name: 'manage-overview' } },
      {
        path: 'overview',
        name: 'manage-overview',
        component: () => import('../views/manage/ManageOverview.vue'),
        meta: { title: '概览' }
      },
      {
        path: 'users',
        name: 'manage-users',
        component: () => import('../views/manage/ManageUsers.vue'),
        meta: { title: '用户管理' }
      },
      {
        path: 'documents',
        name: 'manage-documents',
        component: () => import('../views/manage/ManageDocuments.vue'),
        meta: { title: '文档与版本' }
      },
      {
        path: 'vector',
        name: 'manage-vector',
        component: () => import('../views/manage/ManageVector.vue'),
        meta: { title: '切片与向量' }
      },
      {
        path: 'configs',
        name: 'manage-configs',
        component: () => import('../views/manage/ManageConfigs.vue'),
        meta: { title: '运行参数' }
      },
      {
        path: 'conversations',
        name: 'manage-conversations',
        component: () => import('../views/manage/ManageConversations.vue'),
        meta: { title: '会话与调试' }
      },
      {
        path: 'retrieval',
        name: 'manage-retrieval',
        component: () => import('../views/manage/ManageRetrieval.vue'),
        meta: { title: '检索调试' }
      },
      {
        path: 'evaluation',
        name: 'manage-evaluation',
        component: () => import('../views/manage/ManageEvaluation.vue'),
        meta: { title: '测试评测' }
      }
    ]
  },
  { path: '/', redirect: '/chat' },
  { path: '/:pathMatch(.*)*', redirect: '/chat' }
]

const router = createRouter({
  history: createWebHistory(),
  routes,
  scrollBehavior: () => ({ top: 0 })
})

router.beforeEach(async (to) => {
  if (!authState.ready) {
    await auth.bootstrap()
  }
  if (to.meta.public) {
    if (authState.token && authState.user) {
      return { path: '/chat' }
    }
    return true
  }
  if (to.meta.requiresAuth && !authState.token) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (to.meta.requiresAdmin && !isAdmin.value) {
    return { path: '/chat' }
  }
  return true
})

export default router
