<script setup lang="ts">
import { ref, watch } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { http, errorMessage, clearCsrf } from '../../api/http'
import { readData } from '../../api/workspace'
import { passwordError, emailError, passwordHint } from './validation'
import { usePageRead } from '../competition/moderation/usePageRead'
import '../../styles/workspace.css'

const router = useRouter()
const page = usePageRead(() => readData<{ emailAvailable: boolean }>('/auth/recovery'))
const { session, data, loading, error, retry } = page
const method = ref<'OFFLINE' | 'RESET'>('OFFLINE')
const email = ref(''),
  code = ref(''),
  password = ref(''),
  again = ref(''),
  busy = ref(false),
  feedback = ref(''),
  problem = ref('')
watch([email, method, () => session.authGeneration], () => {
  code.value = ''
  password.value = ''
  again.value = ''
  feedback.value = ''
  problem.value = ''
})
async function submit(sendMail = false) {
  if (busy.value || session.user) return
  feedback.value = ''
  problem.value = emailError(email.value.trim())
  if (!sendMail && !problem.value)
    problem.value =
      passwordError(password.value) ||
      (password.value === again.value ? '' : '两次输入的新密码不一致。')
  if (problem.value) return
  if (method.value === 'RESET' && !data.value?.emailAvailable) return
  const identity = page.capture()
  busy.value = true
  try {
    if (sendMail) {
      await http.post('/auth/recovery/email', { email: email.value.trim() })
      if (page.current(identity))
        feedback.value =
          '如果账号存在且已核实邮箱，会收到有效期 10 分钟的验证码。请至少等一分钟再申请。'
      return
    }
    await http.post('/auth/recovery/reset', {
      email: email.value.trim(),
      method: method.value,
      code: code.value.trim(),
      newPassword: password.value,
    })
    clearCsrf()
    if (page.current(identity))
      await router.replace({ name: 'login', query: { passwordChanged: '1' } })
  } catch (e) {
    if (page.current(identity)) problem.value = errorMessage(e)
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <main class="page-container workspace recovery-page">
    <RouterLink to="/login">返回登录</RouterLink>
    <h1>找回密码</h1>
    <div v-if="session.user" class="sheet">
      <p>你已登录，可直接到账号安全中修改密码或设置恢复码。</p>
      <RouterLink to="/account/security">前往账号安全</RouterLink>
    </div>
    <form v-else class="sheet" @submit.prevent="submit()">
      <fieldset :disabled="busy">
        <h2>选择找回方式</h2>
        <div class="toolbar">
          <label><input v-model="method" type="radio" value="OFFLINE" />本机恢复码</label>
          <label
            ><input
              v-model="method"
              type="radio"
              value="RESET"
              :disabled="!data?.emailAvailable"
            />邮箱验证码</label
          >
        </div>
        <p v-if="loading">正在检查邮件服务…</p>
        <p v-else-if="error" role="alert">
          {{ error }} <button type="button" @click="retry">重试</button>
        </p>
        <p v-else-if="!data?.emailAvailable">本机未配置邮件服务，邮箱找回不可用。</p>
        <p v-if="method === 'OFFLINE'">
          请使用之前在「账号安全」生成并自行保存的恢复码。没有保存过时，可先检查其他浏览器中是否仍能登录。
        </p>
        <p v-else>仅已验证的邮箱可收到找回验证码。点击发送会委托邮件服务投递。</p>
        <label class="field"
          >注册邮箱<input
            v-model="email"
            type="email"
            autocomplete="username"
            required
            maxlength="254"
        /></label>
        <div v-if="method === 'RESET'" class="toolbar">
          <button type="button" @click="submit(true)">发送验证码</button>
        </div>
        <label class="field"
          >{{ method === 'RESET' ? '邮箱验证码' : '一次性恢复码'
          }}<input
            v-model="code"
            type="password"
            autocomplete="one-time-code"
            maxlength="128"
            required
        /></label>
        <div class="fields">
          <label class="field"
            >新密码<input
              type="password"
              v-model="password"
              autocomplete="new-password"
              maxlength="72"
              required
          /></label>
          <label class="field"
            >再次输入新密码<input
              type="password"
              v-model="again"
              autocomplete="new-password"
              maxlength="72"
              required
          /></label>
        </div>
        <p>
          {{ passwordHint }}重设后请重新登录，所有旧会话、旧恢复码及待处理的停用或注销申请都将失效。
        </p>
        <p v-if="feedback" class="success" role="status">{{ feedback }}</p>
        <p v-if="problem" class="problem" role="alert">{{ problem }}</p>
        <button class="primary" :disabled="busy || !code.trim()">
          {{ busy ? '处理中…' : '重设密码' }}
        </button>
      </fieldset>
    </form>
  </main>
</template>
<style scoped>
.recovery-page {
  max-width: 640px;
}
.recovery-page .field {
  margin-top: 12px;
}
</style>
