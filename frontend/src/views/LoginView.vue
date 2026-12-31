<script setup>
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AuthShell from '../components/AuthShell.vue'
import { auth } from '../stores/auth.js'
import { notify } from '../utils/toast.js'

const router = useRouter()
const route = useRoute()
const form = reactive({ username: '', password: '' })
const loading = ref(false)
const error = ref('')

async function submit() {
  error.value = ''
  if (!form.username.trim() || !form.password) {
    error.value = '请输入用户名和密码'
    return
  }
  loading.value = true
  try {
    const user = await auth.login(form.username.trim(), form.password)
    notify(`欢迎回来，${user.username}`, 'success')
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/chat'
    await router.replace(redirect)
  } catch (err) {
    error.value = err?.message || '登录失败'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <AuthShell>
    <div class="auth-head">
      <h2>登录账号</h2>
      <p>使用你的 normalAssistant 账号继续</p>
    </div>
    <form class="auth-form" @submit.prevent="submit">
      <div class="field">
        <label class="label" for="login-username">用户名</label>
        <input
          id="login-username"
          v-model="form.username"
          class="input"
          type="text"
          autocomplete="username"
          placeholder="请输入用户名"
          autofocus
        />
      </div>
      <div class="field">
        <label class="label" for="login-password">密码</label>
        <input
          id="login-password"
          v-model="form.password"
          class="input"
          type="password"
          autocomplete="current-password"
          placeholder="请输入密码"
        />
      </div>
      <p v-if="error" class="error-box">{{ error }}</p>
      <button class="btn btn-primary btn-block auth-submit" type="submit" :disabled="loading">
        <span v-if="loading" class="spinner spinner-light"></span>
        {{ loading ? '登录中…' : '登录' }}
      </button>
    </form>
    <div class="auth-foot">
      <span>还没有账号？</span>
      <router-link :to="{ name: 'register', query: route.query.redirect ? { redirect: route.query.redirect } : {} }">
        注册普通用户
      </router-link>
    </div>
    <div class="auth-tip">
      <strong>角色说明</strong>
      <p>管理员可维护文档、用户、运行参数与调试；普通用户问答并查看自己的会话。</p>
    </div>
  </AuthShell>
</template>

<style scoped>
.auth-head {
  margin-bottom: 26px;
}
.auth-head h2 {
  font-size: 26px;
  font-weight: 750;
  letter-spacing: -0.02em;
  margin-bottom: 6px;
}
.auth-head p {
  color: var(--text-soft);
  font-size: 14px;
}
.auth-submit {
  margin-top: 8px;
  padding: 11px 16px;
}
.auth-foot {
  margin-top: 22px;
  text-align: center;
  color: var(--text-soft);
  font-size: 13px;
  display: flex;
  justify-content: center;
  gap: 6px;
}
.auth-foot a {
  font-weight: 600;
}
.auth-tip {
  margin-top: 28px;
  padding: 14px 16px;
  border-radius: 12px;
  background: #f1f5f9;
  border: 1px solid #e2e8f0;
  font-size: 12px;
  color: var(--text-soft);
}
.auth-tip strong {
  display: block;
  margin-bottom: 3px;
  color: var(--text);
}
.error-box {
  background: var(--danger-soft);
  color: #991b1b;
  padding: 9px 12px;
  border-radius: 8px;
  font-size: 13px;
  margin-bottom: 4px;
}
</style>
