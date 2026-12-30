<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { ElButton, ElSkeleton } from 'element-plus'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { useSessionStore } from '../../../stores/session'
import { securityApi } from './api'
import type { PasswordChange, SecuritySession } from './types'
import PasswordChangeForm from './PasswordChangeForm.vue'
import SessionRevokeForm from './SessionRevokeForm.vue'

const session = useSessionStore()
const router = useRouter()
const details = ref<SecuritySession | null>(null)
const loading = ref(false)
const action = ref<'password' | 'revoke' | null>(null)
const readError = ref('')
const feedback = ref('')
const requiresLogin = ref(false)
let identityGeneration = 0
const current = (generation: number, userId: string, authGeneration: number) =>
  generation === identityGeneration &&
  session.user?.id === userId &&
  session.authGeneration === authGeneration
onBeforeUnmount(() => identityGeneration++)

async function load() {
  if (!session.user || loading.value) return
  const userId = session.user.id
  const authGeneration = session.authGeneration
  const generation = identityGeneration
  loading.value = true
  readError.value = ''
  try {
    const result = await securityApi.read()
    if (current(generation, userId, authGeneration)) details.value = result
  } catch (error) {
    if (!current(generation, userId, authGeneration)) return
    readError.value = errorMessage(error)
    if (
      error instanceof ApiError &&
      error.status === 401 &&
      session.clearIfCurrent(userId, authGeneration)
    )
      await router.replace({ name: 'login', query: { sessionExpired: '1' } })
  } finally {
    if (current(generation, userId, authGeneration)) loading.value = false
  }
}
watch(
  [() => session.user?.id, () => session.authGeneration],
  () => {
    identityGeneration++
    details.value = null
    loading.value = false
    action.value = null
    readError.value = ''
    feedback.value = ''
    requiresLogin.value = false
    if (session.user) void load()
  },
  { immediate: true },
)
async function reload() {
  if (session.user) await load()
  else await session.restoreSession()
}
async function mutate(kind: 'password' | 'revoke', input: PasswordChange | string) {
  if (!session.user || action.value || requiresLogin.value) return
  const userId = session.user.id
  const authGeneration = session.authGeneration
  const generation = identityGeneration
  action.value = kind
  feedback.value = ''
  try {
    if (kind === 'password') await securityApi.changePassword(input as PasswordChange)
    else await securityApi.revokeSessions(input as string)
    if (!current(generation, userId, authGeneration)) return
    if (session.clearIfCurrent(userId, authGeneration))
      await router.replace({
        name: 'login',
        query: kind === 'password' ? { passwordChanged: '1' } : { sessionsRevoked: '1' },
      })
  } catch (error) {
    if (!current(generation, userId, authGeneration)) return
    feedback.value = errorMessage(error)
    if (error instanceof ApiError) {
      requiresLogin.value = error.status === 409 || error.status === 401
      if (error.status === 401 && session.clearIfCurrent(userId, authGeneration))
        await router.replace({ name: 'login', query: { sessionExpired: '1' } })
    }
  } finally {
    if (current(generation, userId, authGeneration)) action.value = null
  }
}
const displayTime = (value: string) =>
  new Date(value).toLocaleString('zh-CN', { hour12: false, timeZoneName: 'short' })
</script>

<template>
  <div class="page-container account-page security-page">
    <div class="page-title-row">
      <div>
        <span class="eyebrow">保护你的账号</span>
        <h1>账号安全</h1>
        <p>修改密码或结束登录前，都需要再次验证当前密码。</p>
      </div>
      <span class="privacy-badge">仅自己可见</span>
    </div>
    <ElSkeleton
      v-if="!session.initialized || session.loading || loading"
      :rows="8"
      animated
      class="form-card"
      aria-label="正在读取账号安全信息"
    />
    <section v-else-if="session.error" class="empty-state form-card">
      <h2>暂时无法确认登录状态</h2>
      <FeedbackAlert :message="session.error" /><ElButton @click="reload">重新加载</ElButton>
    </section>
    <section v-else-if="!session.user" class="empty-state form-card">
      <h2>登录后管理账号安全</h2>
      <p>请先登录，再修改密码或退出全部登录。</p>
      <RouterLink to="/login" class="button-link primary">去登录</RouterLink>
    </section>
    <section v-else-if="!details" class="empty-state form-card">
      <h2>暂时无法读取账号安全信息</h2>
      <FeedbackAlert :message="readError" /><ElButton @click="reload">重新加载</ElButton>
    </section>
    <div v-else class="form-card security-card">
      <div class="session-summary">
        <h2>当前登录</h2>
        <p>
          <RouterLink class="text-link" to="/account/security/recovery"
            >设置恢复码、验证邮箱或申请停用与注销 →</RouterLink
          >
        </p>
        <dl>
          <div>
            <dt>登录时间</dt>
            <dd>{{ displayTime(details.sessionStartedAt) }}</dd>
          </div>
          <div>
            <dt>最晚重新登录时间</dt>
            <dd>{{ displayTime(details.absoluteExpiresAt) }}</dd>
          </div>
        </dl>
        <p>长时间未操作也会退出登录。以上时间由服务器提供；关闭或重启服务后需要重新登录。</p>
      </div>
      <FeedbackAlert :message="feedback" />
      <RouterLink v-if="requiresLogin" to="/login" class="text-link"
        >登录状态已变化，重新登录</RouterLink
      >
      <PasswordChangeForm
        :key="`password-${identityGeneration}`"
        :disabled="!!action || requiresLogin"
        :busy="action === 'password'"
        @submit="mutate('password', $event)"
      />
      <SessionRevokeForm
        :key="`revoke-${identityGeneration}`"
        :disabled="!!action || requiresLogin"
        :busy="action === 'revoke'"
        @submit="mutate('revoke', $event)"
      />
      <p class="security-footer-note">
        改密或退出全部会话会使恢复码、验证码和待受理的账号申请失效。重新登录后请设置新的恢复码。
      </p>
    </div>
  </div>
</template>
