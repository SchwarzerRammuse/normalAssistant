<script setup>
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppIcon from '../components/AppIcon.vue'
import { auth, authState } from '../stores/auth.js'
import { roleLabel } from '../utils/format.js'

const route = useRoute()
const router = useRouter()
const sidebarOpen = ref(false)

const pageTitle = computed(() => route.meta?.title || '管理后台')
const user = computed(() => authState.user)
const initial = computed(() => (user.value?.username || '?').slice(0, 1).toUpperCase())

const NAV_GROUPS = [
  {
    title: '工作台',
    items: [
      { name: 'manage-overview', label: '概览', icon: 'grid' },
      { name: 'manage-users', label: '用户管理', icon: 'users' }
    ]
  },
  {
    title: '知识库',
    items: [
      { name: 'manage-documents', label: '文档与版本', icon: 'file' },
      { name: 'manage-vector', label: '切片与向量', icon: 'layers' }
    ]
  },
  {
    title: '运行与调试',
    items: [
      { name: 'manage-configs', label: '运行参数', icon: 'sliders' },
      { name: 'manage-conversations', label: '会话与调试', icon: 'chat' },
      { name: 'manage-retrieval', label: '检索调试', icon: 'search' }
    ]
  },
  {
    title: '评测',
    items: [{ name: 'manage-evaluation', label: '测试评测', icon: 'activity' }]
  }
]

function logout() {
  auth.logout()
  router.replace('/login')
}
</script>

<template>
  <div class="manage-shell">
    <aside class="manage-sidebar" :class="{ open: sidebarOpen }">
      <div class="sidebar-brand">
        <span class="brand-logo">N</span>
        <div>
          <strong>normalAssistant</strong>
          <span>管理后台</span>
        </div>
        <button class="icon-btn sidebar-close" type="button" aria-label="关闭侧栏" @click="sidebarOpen = false">
          <AppIcon name="close" :size="18" />
        </button>
      </div>

      <nav class="nav-groups">
        <div v-for="group in NAV_GROUPS" :key="group.title" class="nav-group">
          <div class="nav-group-title">{{ group.title }}</div>
          <router-link
            v-for="item in group.items"
            :key="item.name"
            :to="{ name: item.name }"
            class="nav-item"
            active-class="active"
            @click="sidebarOpen = false"
          >
            <AppIcon :name="item.icon" :size="17" />
            <span>{{ item.label }}</span>
          </router-link>
        </div>
      </nav>

      <div class="sidebar-foot">
        <router-link to="/chat" class="back-chat">
          <AppIcon name="arrowLeft" :size="16" /> 返回问答
        </router-link>
        <div class="user-card">
          <span class="avatar">{{ initial }}</span>
          <div class="user-meta">
            <strong>{{ user?.username }}</strong>
            <span>{{ roleLabel(user?.role) }}</span>
          </div>
          <button class="icon-btn sidebar-logout" type="button" title="退出登录" @click="logout">
            <AppIcon name="logout" :size="17" />
          </button>
        </div>
      </div>
    </aside>

    <div v-if="sidebarOpen" class="sidebar-overlay" @click="sidebarOpen = false"></div>

    <div class="manage-main">
      <header class="manage-topbar">
        <button class="icon-btn mobile-menu" type="button" aria-label="打开菜单" @click="sidebarOpen = true">
          <AppIcon name="menu" :size="20" />
        </button>
        <div class="topbar-title">
          <span class="crumb">管理后台</span>
          <span class="crumb-sep">/</span>
          <span class="current">{{ pageTitle }}</span>
        </div>
        <div class="topbar-actions">
          <router-link to="/chat" class="btn btn-sm btn-ghost">
            <AppIcon name="chat" :size="15" /> 去问答
          </router-link>
        </div>
      </header>
      <div class="manage-content">
        <router-view />
      </div>
    </div>
  </div>
</template>

<style scoped>
.manage-shell {
  height: 100%;
  display: flex;
  background: var(--bg);
  overflow: hidden;
}
.manage-sidebar {
  width: 244px;
  flex: none;
  background: var(--sidebar-bg);
  color: var(--sidebar-text);
  display: flex;
  flex-direction: column;
  padding: 16px 12px 12px;
  z-index: 40;
}
.sidebar-brand {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 4px 6px 18px;
}
.brand-logo {
  width: 36px;
  height: 36px;
  border-radius: 11px;
  background: linear-gradient(135deg, #2dd4bf, #0d9488);
  color: #042f2e;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-weight: 800;
  font-size: 18px;
  flex: none;
}
.sidebar-brand strong {
  display: block;
  color: #f1f5f9;
  font-size: 14px;
}
.sidebar-brand span {
  display: block;
  font-size: 11px;
  color: var(--sidebar-muted);
}
.sidebar-close {
  display: none;
  margin-left: auto;
  color: var(--sidebar-muted);
}
.sidebar-close:hover {
  background: rgba(148, 163, 184, 0.14);
  color: #fff;
}
.nav-groups {
  flex: 1;
  overflow-y: auto;
  min-height: 0;
  padding-right: 2px;
}
.nav-group {
  margin-bottom: 18px;
}
.nav-group-title {
  padding: 0 10px 7px;
  font-size: 10.5px;
  font-weight: 700;
  letter-spacing: 0.08em;
  text-transform: uppercase;
  color: var(--sidebar-muted);
}
.nav-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 10px;
  border-radius: 9px;
  color: #cbd5e1;
  font-size: 13px;
  font-weight: 500;
  transition: all 0.14s ease;
  margin-bottom: 2px;
}
.nav-item:hover {
  background: var(--sidebar-bg-soft);
  color: #f1f5f9;
}
.nav-item.active {
  background: rgba(20, 184, 166, 0.16);
  color: #5eead4;
  font-weight: 600;
}
.sidebar-foot {
  padding-top: 10px;
  border-top: 1px solid rgba(148, 163, 184, 0.16);
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.back-chat {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 9px 10px;
  border-radius: 9px;
  color: #cbd5e1;
  font-size: 13px;
  font-weight: 500;
  background: rgba(148, 163, 184, 0.1);
}
.back-chat:hover {
  background: rgba(45, 212, 191, 0.14);
  color: #5eead4;
}
.user-card {
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 4px 4px;
}
.avatar {
  width: 32px;
  height: 32px;
  border-radius: 10px;
  background: linear-gradient(135deg, #38bdf8, #6366f1);
  color: #fff;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-weight: 700;
  font-size: 13px;
  flex: none;
}
.user-meta {
  flex: 1;
  min-width: 0;
}
.user-meta strong {
  display: block;
  color: #f1f5f9;
  font-size: 13px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.user-meta span {
  font-size: 11px;
  color: var(--sidebar-muted);
}
.sidebar-logout {
  color: #94a3b8;
}
.sidebar-logout:hover {
  background: rgba(248, 113, 113, 0.16);
  color: #fca5a5;
}
.sidebar-overlay {
  display: none;
}
.manage-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  min-height: 0;
}
.manage-topbar {
  flex: none;
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 0 30px;
  height: 56px;
  background: var(--surface);
  border-bottom: 1px solid var(--border);
}
.mobile-menu {
  display: none;
}
.topbar-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  min-width: 0;
}
.crumb {
  color: var(--text-muted);
}
.crumb-sep {
  color: var(--border-strong);
}
.current {
  font-weight: 700;
  color: var(--text);
}
.topbar-actions {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 8px;
}
.manage-content {
  flex: 1;
  overflow-y: auto;
  min-height: 0;
}
@media (max-width: 900px) {
  .manage-sidebar {
    position: fixed;
    inset: 0 auto 0 0;
    transform: translateX(-105%);
    transition: transform 0.24s cubic-bezier(0.22, 1, 0.36, 1);
    box-shadow: 14px 0 40px rgba(15, 23, 42, 0.3);
  }
  .manage-sidebar.open {
    transform: translateX(0);
  }
  .sidebar-close {
    display: inline-flex;
  }
  .sidebar-overlay {
    display: block;
    position: fixed;
    inset: 0;
    background: rgba(15, 23, 42, 0.42);
    z-index: 35;
  }
  .mobile-menu {
    display: inline-flex;
  }
  .manage-topbar {
    padding: 0 14px;
  }
}
</style>
