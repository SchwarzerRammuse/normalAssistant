<script setup>
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AuthShell from '../components/AuthShell.vue'
import { auth } from '../stores/auth.js'
import { notify } from '../utils/toast.js'

const router = useRouter()
const route = useRoute()
const form = reactive({ username: '', password: '', confirm: '' })
const loading = ref(false)
const error = ref('')

async function submit() {
  error.value = ''
  const username = form.username.trim()
  if (!username || !form.password) {
    error.value = '请填写用户名和密码'
    return
  }
  if (form.password.length < 6) {
    error.value = '密码至少 6 位'
    return
  }
  if (form.password !== form.confirm) {
    error.value = '两次输入的密码不一致'
    return
  }
  loading.value = true
  try {
    await auth.register(username, form.password)
    notify('注册成功，已自动登录', 'success')
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/chat'
    await router.replace(redirect)
  } catch (err) {
    error.value = err?.message || '注册失败'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <AuthShell>
    <div class="auth-head">
      <h2>注册普通用户</h2>
      <p>创建账号后即可与私有知识库对话</p>
    </div>
    <form class="auth-form" @submit.prevent="submit">
      <div class="field">
        <label class="label" for="reg-username">用户名</label>
        <input
          id="reg-username"
          v-model="form.username"
          class="input"
          type="text"
          autocomplete="username"
          placeholder="3–32 位字母、数字、下划线或中文"
          autofocus
        />
      </div>
      <div class="field">
        <label class="label" for="reg-password">密码</label>
        <input
          id="reg-password"
          v-model="form.password"
          class="input"
          type="password"
          autocomplete="new-password"
          placeholder="至少 6 位"
        />
      </div>
      <div class="field">
        <label class="label" for="reg-confirm">确认密码</label>
        <input
          id="reg-confirm"
          v-model="form.confirm"
          class="input"
          type="password"
          autocomplete="new-password"
          placeholder="再次输入密码"
        />
      </div>
      <p v-if="error" class="error-box">{{ error }}</p>
      <button class="btn btn-primary btn-block auth-submit" type="submit" :disabled="loading">
        <span v-if="loading" class="spinner spinner-light"></span>
        {{ loading ? '注册中…' : '注册并登录' }}
      </button>
    </form>
    <div class="auth-foot">
      <span>已有账号？</span>
      <router-link :to="{ name: 'login', query: route.query.redirect ? { redirect: route.query.redirect } : {} }">
        返回登录
      </router-link>
    </div>
  </AuthShell>
</template>

<style scoped>
.auth-head {
  margin-bottom: 24px;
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
.error-box {
  background: var(--danger-soft);
  color: #991b1b;
  padding: 9px 12px;
  border-radius: 8px;
  font-size: 13px;
  margin-bottom: 4px;
}
</style>
