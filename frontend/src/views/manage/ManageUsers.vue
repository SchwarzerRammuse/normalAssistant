<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import AppIcon from '../../components/AppIcon.vue'
import BaseModal from '../../components/BaseModal.vue'
import { manageApi } from '../../api/index.js'
import { authState } from '../../stores/auth.js'
import { formatDateTime, roleLabel } from '../../utils/format.js'
import { notify, notifyError } from '../../utils/toast.js'

const users = ref([])
const loading = ref(false)
const keyword = ref('')
const roleFilter = ref('')

async function load() {
  loading.value = true
  try {
    const list = await manageApi.listUsers()
    users.value = Array.isArray(list) ? list : []
  } catch (error) {
    notifyError(error, '加载用户失败')
  } finally {
    loading.value = false
  }
}

onMounted(load)

function enabledFlag(user) {
  return user.enabled === true || user.enabled === 1 || user.enabled === 'true'
}

const counts = computed(() => ({
  total: users.value.length,
  admin: users.value.filter((u) => u.role === 'admin').length,
  normal: users.value.filter((u) => u.role === 'normal').length,
  disabled: users.value.filter((u) => !enabledFlag(u)).length
}))

const filteredUsers = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return users.value.filter((u) => {
    if (roleFilter.value && u.role !== roleFilter.value) return false
    if (kw && !String(u.username || '').toLowerCase().includes(kw)) return false
    return true
  })
})

// ---------- 新建用户 ----------
const createOpen = ref(false)
const createForm = reactive({ username: '', password: '', role: 'normal' })
const creating = ref(false)
const createError = ref('')

function openCreate() {
  createForm.username = ''
  createForm.password = ''
  createForm.role = 'normal'
  createError.value = ''
  createOpen.value = true
}

async function submitCreate() {
  createError.value = ''
  const username = createForm.username.trim()
  if (!username) {
    createError.value = '请输入用户名'
    return
  }
  if (!createForm.password || createForm.password.length < 6) {
    createError.value = '密码至少 6 位'
    return
  }
  creating.value = true
  try {
    await manageApi.createUser({ username, password: createForm.password, role: createForm.role })
    createOpen.value = false
    notify('用户创建成功', 'success')
    await load()
  } catch (error) {
    createError.value = error?.message || '创建失败'
  } finally {
    creating.value = false
  }
}

// ---------- 编辑用户 ----------
const editOpen = ref(false)
const editTarget = ref(null)
const editForm = reactive({ role: 'normal', enabled: true, newPassword: '' })
const savingEdit = ref(false)
const editError = ref('')

function openEdit(user) {
  editTarget.value = user
  editForm.role = user.role
  editForm.enabled = enabledFlag(user)
  editForm.newPassword = ''
  editError.value = ''
  editOpen.value = true
}

async function submitEdit() {
  if (!editTarget.value) return
  editError.value = ''
  if (editForm.newPassword && editForm.newPassword.length < 6) {
    editError.value = '新密码至少 6 位（留空表示不修改）'
    return
  }
  savingEdit.value = true
  try {
    const payload = { role: editForm.role, enabled: editForm.enabled }
    if (editForm.newPassword) payload.newPassword = editForm.newPassword
    await manageApi.updateUser(editTarget.value.id, payload)
    editOpen.value = false
    notify('用户信息已更新', 'success')
    await load()
  } catch (error) {
    editError.value = error?.message || '保存失败'
  } finally {
    savingEdit.value = false
  }
}

async function quickToggleEnabled(user) {
  const next = !enabledFlag(user)
  try {
    await manageApi.updateUser(user.id, { enabled: next })
    notify(`已${next ? '启用' : '停用'}用户 ${user.username}`, 'success')
    await load()
  } catch (error) {
    notifyError(error, '操作失败')
  }
}

// ---------- 删除用户 ----------
const deleteTarget = ref(null)
const deleting = ref(false)

async function confirmDelete() {
  if (!deleteTarget.value) return
  deleting.value = true
  try {
    await manageApi.deleteUser(deleteTarget.value.id)
    notify('用户已删除', 'success')
    deleteTarget.value = null
    await load()
  } catch (error) {
    notifyError(error, '删除用户失败')
  } finally {
    deleting.value = false
  }
}

function isSelf(user) {
  return user.id === authState.user?.id
}
</script>

<template>
  <div class="page">
    <div class="page-header">
      <div>
        <h1 class="page-title">用户管理</h1>
        <p class="page-sub">维护 admin 与 normal 两种角色；普通用户只能看到自己的会话与私有文档范围</p>
      </div>
      <button class="btn btn-primary" type="button" @click="openCreate">
        <AppIcon name="plus" :size="17" /> 新建用户
      </button>
    </div>

    <div class="mini-stats">
      <div class="mini-stat"><span>全部用户</span><strong>{{ counts.total }}</strong></div>
      <div class="mini-stat"><span>管理员</span><strong>{{ counts.admin }}</strong></div>
      <div class="mini-stat"><span>普通用户</span><strong>{{ counts.normal }}</strong></div>
      <div class="mini-stat"><span>已停用</span><strong>{{ counts.disabled }}</strong></div>
    </div>

    <div class="toolbar filter-bar">
      <div class="search-box">
        <AppIcon name="search" :size="16" />
        <input v-model="keyword" class="search-input" type="text" placeholder="按用户名搜索" />
      </div>
      <select v-model="roleFilter" class="select role-select">
        <option value="">全部角色</option>
        <option value="admin">管理员 admin</option>
        <option value="normal">普通用户 normal</option>
      </select>
      <div class="toolbar-spacer"></div>
      <button class="btn" type="button" :disabled="loading" @click="load">
        <span v-if="loading" class="spinner"></span>
        <AppIcon v-else name="refresh" :size="16" /> 刷新
      </button>
    </div>

    <div class="table-wrap">
      <table class="data-table">
        <thead>
          <tr>
            <th>ID</th>
            <th>用户名</th>
            <th>角色</th>
            <th>状态</th>
            <th>创建时间</th>
            <th>更新时间</th>
            <th>操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-if="loading && !users.length">
            <td colspan="7"><div class="loading-line"><span class="spinner"></span> 加载中…</div></td>
          </tr>
          <tr v-else-if="!filteredUsers.length">
            <td colspan="7">
              <div class="empty-state">
                <strong>{{ users.length ? '没有匹配的用户' : '还没有用户' }}</strong>
                {{ users.length ? '调整搜索条件后重试' : '点击右上角「新建用户」添加' }}
              </div>
            </td>
          </tr>
          <tr v-for="user in filteredUsers" :key="user.id">
            <td class="mono muted">#{{ user.id }}</td>
            <td>
              <div class="user-cell">
                <span class="avatar-sm" :class="user.role">{{ (user.username || '?').slice(0, 1).toUpperCase() }}</span>
                <div>
                  <strong>{{ user.username }}</strong>
                  <span v-if="isSelf(user)" class="self-tag">当前登录</span>
                </div>
              </div>
            </td>
            <td>
              <span class="badge" :class="user.role === 'admin' ? 'badge-purple' : 'badge-blue'">{{ roleLabel(user.role) }}</span>
            </td>
            <td>
              <span class="badge" :class="enabledFlag(user) ? 'badge-green' : 'badge-gray'">
                {{ enabledFlag(user) ? '启用' : '停用' }}
              </span>
            </td>
            <td class="soft">{{ formatDateTime(user.createdAt) }}</td>
            <td class="soft">{{ formatDateTime(user.updatedAt) }}</td>
            <td>
              <div class="table-actions">
                <button class="btn btn-sm" type="button" @click="openEdit(user)">
                  <AppIcon name="edit" :size="14" /> 编辑
                </button>
                <button
                  class="btn btn-sm"
                  type="button"
                  :disabled="isSelf(user)"
                  :title="isSelf(user) ? '不能停用当前登录账号' : ''"
                  @click="quickToggleEnabled(user)"
                >
                  {{ enabledFlag(user) ? '停用' : '启用' }}
                </button>
                <button
                  class="btn btn-sm btn-danger-ghost"
                  type="button"
                  :disabled="isSelf(user)"
                  :title="isSelf(user) ? '不能删除当前登录账号' : ''"
                  @click="deleteTarget = user"
                >
                  <AppIcon name="trash" :size="14" /> 删除
                </button>
              </div>
            </td>
          </tr>
        </tbody>
      </table>
    </div>

    <!-- 新建用户 -->
    <BaseModal :open="createOpen" title="新建用户" width="460px" @close="createOpen = false">
      <form @submit.prevent="submitCreate">
        <div class="field">
          <label class="label" for="new-username">用户名</label>
          <input id="new-username" v-model="createForm.username" class="input" type="text" maxlength="32" placeholder="3–32 位用户名" />
        </div>
        <div class="field">
          <label class="label" for="new-password">初始密码</label>
          <input id="new-password" v-model="createForm.password" class="input" type="password" placeholder="至少 6 位" />
        </div>
        <div class="field">
          <label class="label" for="new-role">角色</label>
          <select id="new-role" v-model="createForm.role" class="select">
            <option value="normal">普通用户 normal</option>
            <option value="admin">管理员 admin</option>
          </select>
        </div>
        <p v-if="createError" class="error-box">{{ createError }}</p>
        <div class="form-actions">
          <button type="button" class="btn" @click="createOpen = false">取消</button>
          <button type="submit" class="btn btn-primary" :disabled="creating">{{ creating ? '创建中…' : '创建' }}</button>
        </div>
      </form>
    </BaseModal>

    <!-- 编辑用户 -->
    <BaseModal :open="editOpen" :title="`编辑用户 · ${editTarget?.username || ''}`" width="460px" @close="editOpen = false">
      <form @submit.prevent="submitEdit">
        <div class="field">
          <label class="label" for="edit-role">角色</label>
          <select id="edit-role" v-model="editForm.role" class="select" :disabled="isSelf(editTarget || {})">
            <option value="normal">普通用户 normal</option>
            <option value="admin">管理员 admin</option>
          </select>
          <span v-if="isSelf(editTarget || {})" class="hint">不能修改当前登录账号的角色</span>
        </div>
        <div class="field">
          <label class="label">账号状态</label>
          <label class="check-row">
            <input v-model="editForm.enabled" type="checkbox" :disabled="isSelf(editTarget || {})" />
            <span>启用该账号（停用后无法登录与调用接口）</span>
          </label>
        </div>
        <div class="field">
          <label class="label" for="edit-password">重置密码（可选）</label>
          <input id="edit-password" v-model="editForm.newPassword" class="input" type="password" placeholder="留空表示不修改，至少 6 位" />
        </div>
        <p v-if="editError" class="error-box">{{ editError }}</p>
        <div class="form-actions">
          <button type="button" class="btn" @click="editOpen = false">取消</button>
          <button type="submit" class="btn btn-primary" :disabled="savingEdit">{{ savingEdit ? '保存中…' : '保存' }}</button>
        </div>
      </form>
    </BaseModal>

    <!-- 删除用户 -->
    <BaseModal :open="Boolean(deleteTarget)" title="删除用户" width="430px" @close="deleteTarget = null">
      <p class="delete-text">确定删除用户「<strong>{{ deleteTarget?.username }}</strong>」吗？</p>
      <p class="delete-warn">该用户的会话与聊天记录也可能受影响，删除后不可恢复；如果账号仍在使用，建议先停用。</p>
      <div class="form-actions">
        <button type="button" class="btn" :disabled="deleting" @click="deleteTarget = null">取消</button>
        <button type="button" class="btn btn-danger" :disabled="deleting" @click="confirmDelete">
          {{ deleting ? '删除中…' : '确认删除' }}
        </button>
      </div>
    </BaseModal>
  </div>
</template>

<style scoped>
.mini-stats {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 16px;
}
.mini-stat {
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: 12px;
  padding: 12px 16px;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.mini-stat span {
  font-size: 12px;
  color: var(--text-muted);
  font-weight: 600;
}
.mini-stat strong {
  font-size: 22px;
  font-weight: 750;
  letter-spacing: -0.02em;
}
.filter-bar {
  margin-bottom: 14px;
}
.search-box {
  display: flex;
  align-items: center;
  gap: 7px;
  padding: 0 11px;
  border: 1px solid var(--border);
  border-radius: var(--radius-sm);
  background: var(--surface);
  height: 36px;
  color: var(--text-muted);
  width: 240px;
  transition: border-color 0.15s ease, box-shadow 0.15s ease;
}
.search-box:focus-within {
  border-color: var(--primary);
  box-shadow: 0 0 0 3px rgba(20, 184, 166, 0.12);
  color: var(--primary);
}
.search-input {
  border: none;
  outline: none;
  background: transparent;
  width: 100%;
  height: 100%;
  color: var(--text);
}
.role-select {
  width: 160px;
  height: 36px;
  padding: 0 10px;
}
.user-cell {
  display: flex;
  align-items: center;
  gap: 9px;
}
.avatar-sm {
  width: 30px;
  height: 30px;
  border-radius: 9px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  font-weight: 700;
  color: #fff;
  flex: none;
  background: linear-gradient(135deg, #38bdf8, #6366f1);
}
.avatar-sm.admin {
  background: linear-gradient(135deg, #a78bfa, #6d28d9);
}
.self-tag {
  display: inline-block;
  margin-left: 6px;
  font-size: 10.5px;
  padding: 0 5px;
  border-radius: 4px;
  background: var(--primary-soft);
  color: var(--primary-ink);
  font-weight: 700;
  vertical-align: 1px;
}
.btn-danger-ghost {
  color: var(--danger);
  border-color: #fecaca;
  background: #fff;
}
.btn-danger-ghost:hover:not(:disabled) {
  background: var(--danger-soft);
  border-color: #fca5a5;
  color: #991b1b;
}
.check-row {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  color: var(--text-soft);
  cursor: pointer;
}
.error-box {
  background: var(--danger-soft);
  color: #991b1b;
  padding: 9px 12px;
  border-radius: 8px;
  font-size: 13px;
  margin-top: 4px;
}
.delete-text {
  font-size: 14px;
  line-height: 1.7;
}
.delete-warn {
  margin-top: 6px;
  font-size: 12.5px;
  color: var(--danger);
  line-height: 1.6;
}
@media (max-width: 720px) {
  .mini-stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .search-box {
    width: 100%;
  }
  .role-select {
    width: 100%;
  }
}
</style>
