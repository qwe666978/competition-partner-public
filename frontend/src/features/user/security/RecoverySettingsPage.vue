<script setup lang="ts">
import { computed, ref, watch, onBeforeUnmount } from 'vue'
import { http } from '../../../api/http'
import { displayTime, readData, writeData } from '../../../api/workspace'
import { useWorkspaceAction } from '../../../components/useWorkspaceAction'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { types, states, type AccountRequest } from './lifecycle'
import '../../../styles/workspace.css'

interface Security {
  recoveryExpiresAt: string | null
  emailAvailable: boolean
  verified: boolean
}
const page = usePageRead(
  async () => ({
    security: await readData<Security>('/me/recovery'),
    history: await readData<AccountRequest[]>('/me/account-requests'),
  }),
  { private: true },
)
const { data, loading, status, session, error, retry } = page
const { perform, busy, feedback, failed } = useWorkspaceAction(page)
const password = ref(''),
  code = ref(''),
  fresh = ref(''),
  confirmed = ref(false)
const mode = ref<'OFFLINE' | 'VERIFY' | 'DEACTIVATE' | 'CLOSE'>('OFFLINE')
const labels = { OFFLINE: '生成新恢复码', VERIFY: '发送验证邮件', ...types }
const pending = computed(() => data.value?.history.find((v) => v.state === 'PENDING'))
const accountAction = computed(() => mode.value === 'DEACTIVATE' || mode.value === 'CLOSE')
function clear() {
  password.value = ''
  code.value = ''
  fresh.value = ''
  confirmed.value = false
}
watch(mode, () => {
  clear()
  feedback.value = ''
})
watch(() => session.authGeneration, clear)
watch(password, () => {
  confirmed.value = false
})
onBeforeUnmount(clear)
async function submit() {
  if (!password.value || !confirmed.value || busy.value) return
  const body = { currentPassword: password.value, confirmed: true }
  const identity = page.capture()
  const type = mode.value
  password.value = ''
  confirmed.value = false
  fresh.value = ''
  if (type === 'OFFLINE') {
    await perform(async () => {
      const result = await writeData<{ code: string }>('/me/recovery/code', body)
      if (page.current(identity)) fresh.value = result.code
    }, '新恢复码已生成，请在离开前保存。')
  } else if (type === 'VERIFY') {
    await perform(
      () => http.post('/me/recovery/email', body),
      '验证邮件已交给邮件服务，请在 10 分钟内填写验证码。',
    )
  } else {
    await perform(
      () => http.post('/me/account-requests', { ...body, changeType: type }),
      '申请已提交，管理员受理前仍可取消。',
    )
  }
}
async function verify() {
  const proof = code.value.trim()
  code.value = ''
  if (proof) await perform(() => http.post('/me/recovery/verify', { code: proof }), '邮箱已验证。')
}
async function cancel(id: string) {
  if (globalThis.confirm('取消这份尚未受理的账号申请？'))
    await perform(() => http.post('/me/account-requests/' + id + '/cancel'), '已取消申请。')
}
</script>
<template>
  <main class="page-container workspace">
    <h1>账号恢复与停用</h1>
    <ReadState
      :login="!session.user"
      :loading="loading"
      :status="status"
      :error="error"
      @retry="retry"
    />
    <p role="status" :class="failed ? 'problem' : 'success'">{{ feedback }}</p>
    <section v-if="fresh && session.user" class="sheet">
      <h2>请立即保存这份恢复码</h2>
      <p>只能使用一次。离开此页后无法再次查看，请保存在安全的位置，不要转发或截图分享。</p>
      <code class="secret">{{ fresh }}</code>
      <button @click="fresh = ''">已保存，隐藏恢复码</button>
    </section>
    <template v-if="data && !loading && !error">
      <section class="sheet">
        <h2>找回方式</h2>
        <div class="row">
          <div>
            <strong>本机恢复码</strong>
            <p>
              {{
                data.security.recoveryExpiresAt
                  ? '有效至 ' + displayTime(data.security.recoveryExpiresAt)
                  : '尚无有效恢复码'
              }}
            </p>
          </div>
          <button :disabled="busy" @click="mode = 'OFFLINE'">设置恢复码</button>
        </div>
        <div class="row">
          <div>
            <strong>邮箱 · {{ data.security.verified ? '已验证' : '未验证' }}</strong>
            <p>
              {{
                data.security.emailAvailable
                  ? '忘记密码时可向已验证的邮箱发送验证码。'
                  : '本机未配置邮件服务，邮箱验证和邮件找回不可用。'
              }}
            </p>
          </div>
          <button
            v-if="!data.security.verified && data.security.emailAvailable"
            :disabled="busy"
            @click="mode = 'VERIFY'"
          >
            验证注册邮箱
          </button>
        </div>
        <div class="row">
          <div>
            <strong>账号状态</strong>
            <p
              v-if="pending?.changeType === 'DEACTIVATE' || (!pending && mode === 'DEACTIVATE')"
              class="callout"
            >
              请在停用前记下你的账号编号 <strong>#{{ session.user?.id }}</strong
              >。以后申请恢复时，管理员可按编号查找记录。请勿提供密码或恢复码。
            </p>
            <p>
              {{
                pending
                  ? '你有申请正在等待管理员处理。'
                  : '停用或注销前，请先转让队长或结束仍在管理的团队。'
              }}
            </p>
          </div>
          <template v-if="!pending"
            ><button :disabled="busy" @click="mode = 'DEACTIVATE'">申请停用</button
            ><button :disabled="busy" @click="mode = 'CLOSE'">申请注销</button></template
          >
          <button v-else :disabled="busy" @click="cancel(pending.requestId)">取消申请</button>
        </div>
      </section>
      <section class="sheet" v-if="!accountAction || !pending">
        <h2>{{ labels[mode] }}</h2>
        <p v-if="mode === 'OFFLINE'">
          新码有效期一年，生成后旧码立即失效。修改密码、重设密码、主动退出全部会话或停用后，请重新生成。
        </p>
        <p v-else-if="mode === 'VERIFY'">
          邮件服务将接收你的注册邮箱和一次性验证码。需要先验证邮箱才能使用邮件找回。
        </p>
        <p v-else>
          管理员受理后将退出所有登录，并停止公开履历。{{
            mode === 'CLOSE'
              ? '账号进入注销处理，不自动删除记录、历史关系和证明材料，不支持在这里恢复。'
              : '账号将停用，如需恢复须联系本机管理员。'
          }}受理前可取消。
        </p>
        <form @submit.prevent="submit">
          <fieldset :disabled="busy">
            <label class="field"
              >当前密码<input
                type="password"
                v-model="password"
                maxlength="72"
                autocomplete="current-password"
                required
            /></label>
            <div class="toolbar">
              <label
                ><input v-model="confirmed" type="checkbox" required />我已核对并确认{{
                  labels[mode]
                }}</label
              >
              <button class="primary" :disabled="!confirmed || !password">
                {{ labels[mode] }}
              </button>
            </div>
          </fieldset>
        </form>
        <form v-if="mode === 'VERIFY' && !data.security.verified" @submit.prevent="verify">
          <label class="field"
            >邮件验证码<input
              type="password"
              v-model="code"
              maxlength="128"
              autocomplete="one-time-code"
              required
          /></label>
          <div class="toolbar"><button :disabled="busy || !code.trim()">确认邮箱</button></div>
        </form>
      </section>
      <section class="sheet" v-if="data.history.length">
        <h2>近期申请</h2>
        <div class="row" v-for="item in data.history" :key="item.requestId">
          <div>
            <strong>{{ types[item.changeType] }}</strong> · {{ displayTime(item.createdAt) }}
            <p v-if="item.explanation">{{ item.explanation }}</p>
          </div>
          <span>{{ states[item.state] }}</span>
        </div>
      </section>
    </template>
  </main>
</template>
<style scoped>
.workspace {
  max-width: 790px;
}
.secret {
  display: block;
  user-select: all;
  letter-spacing: 0.035em;
  padding: 12px;
  background: #eef4ff;
  margin: 14px 0;
  overflow-wrap: anywhere;
}
</style>
