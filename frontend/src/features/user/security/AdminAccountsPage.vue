<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { http } from '../../../api/http'
import { isId } from '../../../api/id'
import { displayTime, readData } from '../../../api/workspace'
import { useWorkspaceAction } from '../../../components/useWorkspaceAction'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { types, statusLabels, type AccountRequest, type AccountAction } from './lifecycle'
import '../../../styles/workspace.css'

// 输入与已提交的筛选分开。后端先查指定账号，再取最近的 50 条，不能只过滤当前页。
const enteredId = ref('')
const filter = ref('')
const filterError = ref('')
const edited = computed(() => enteredId.value.trim() !== filter.value)
const page = usePageRead(
  async () => {
    const id = filter.value
    const params = id ? { userId: id } : undefined
    const [requests, actions] = await Promise.all([
      readData<AccountRequest[]>('/admin/account-requests', params),
      readData<AccountAction[]>('/admin/account-actions', params),
    ])
    if (id && [...requests, ...actions].some((row) => row.userId !== id)) {
      throw new Error('返回的账号与查询不符')
    }
    return { requests, actions }
  },
  { private: true, key: () => filter.value },
)
const { data, session, loading, status, error, retry } = page
const { perform, busy, feedback, failed } = useWorkspaceAction(page)
const focus = ref<{ request: string; label: string; restore: boolean }>(),
  reason = ref(''),
  accept = ref(false),
  confirmed = ref(false)
function search(id: string) {
  if (busy.value || loading.value) return
  if (id && !isId(id)) {
    filterError.value = '请填写有效的数字编号，不含 # 或前导零。'
    return
  }
  filterError.value = ''
  feedback.value = ''
  enteredId.value = id
  if (filter.value === id) void retry()
  else filter.value = id
}
watch([() => session.user?.id, () => session.authGeneration], () => {
  filter.value = ''
  enteredId.value = ''
  filterError.value = ''
  reason.value = ''
  focus.value = undefined
})
function choose(id: string, label: string, restore = false) {
  focus.value = { request: id, label, restore }
  reason.value = ''
  accept.value = restore
  confirmed.value = false
  feedback.value = ''
}
watch([reason, accept], () => (confirmed.value = false))
watch(data, () => (focus.value = undefined))
async function submit() {
  if (!confirmed.value || !reason.value.trim() || !focus.value) return
  const { request, restore } = focus.value
  const payload = { confirmed: true, accept: accept.value, explanation: reason.value.trim() }
  await perform(
    () =>
      http.post(
        '/admin/account-requests/' + request + (restore ? '/restore' : '/decision'),
        payload,
      ),
    '处理成功，最新状态已重新读取。',
  )
}
</script>
<template>
  <main class="page-container workspace">
    <RouterLink to="/account">个人中心</RouterLink>
    <h1>账号申请</h1>
    <p>
      本人发起、另一名管理员受理。处理不会删除历史或材料。只可恢复本流程停用的成年用户，禁止代替用户申请注销。
    </p>
    <form
      v-if="!focus && session.user?.roles.includes('ADMIN')"
      role="search"
      class="toolbar"
      @submit.prevent="search(enteredId.trim())"
    >
      <label
        >账号编号
        <input
          v-model="enteredId"
          autocomplete="off"
          inputmode="numeric"
          placeholder="输入数字编号"
          @input="filterError = ''"
        />
      </label>
      <button :disabled="busy || loading">查找账号</button>
      <button
        type="button"
        :disabled="busy || loading || (!filter && !enteredId)"
        @click="search('')"
      >
        清除筛选
      </button>
      <span v-if="filterError" class="problem" role="alert">{{ filterError }}</span>
    </form>
    <ReadState
      :login="!session.user"
      :loading="loading"
      :status="status"
      :error="error"
      @retry="retry"
    />
    <p role="status" :class="failed ? 'problem' : 'success'">{{ feedback }}</p>
    <template v-if="data && !loading && !error">
      <p v-if="!focus" role="status">
        {{ filter ? '仅查看账号 #' + filter : '查看所有账号' }} · 最多显示 50 份待处理申请和最近 50
        条变更。较早停用的账号可按编号查找。
      </p>
      <section class="sheet" v-if="!focus">
        <h2>待处理</h2>
        <p v-if="!data.requests.length">没有需要你处理的申请。</p>
        <div class="row" v-for="item in data.requests" :key="item.requestId">
          <div>
            账号 #{{ item.userId }} · {{ types[item.changeType] }}
            <p>{{ displayTime(item.createdAt) }}</p>
          </div>
          <button
            :disabled="edited || busy"
            @click="choose(item.requestId, '账号 #' + item.userId + ' · ' + types[item.changeType])"
          >
            处理申请
          </button>
        </div>
        <button @click="retry">刷新列表</button>
      </section>
      <form v-else class="sheet" @submit.prevent="submit">
        <h2>{{ focus.label }}</h2>
        <p v-if="focus.restore" class="callout">
          账号编号只用于查找。请先核对申请人身份与停用记录，不要索取密码或恢复码。
        </p>
        <fieldset :disabled="busy">
          <div class="toolbar" v-if="!focus.restore">
            <label><input type="radio" v-model="accept" :value="true" />受理并停止登录</label
            ><label><input type="radio" v-model="accept" :value="false" />不受理</label>
          </div>
          <label class="field"
            >处理说明（不写邮箱、密码或隐私材料）<textarea
              v-model="reason"
              maxlength="500"
              rows="3"
              required
            ></textarea>
          </label>
          <label class="choice"
            ><input type="checkbox" v-model="confirmed" required />我已复核账号、请求与结果</label
          >
          <div class="toolbar">
            <button class="primary" :disabled="!confirmed || !reason.trim()">确认处理</button
            ><button type="button" @click="focus = undefined">返回列表</button>
          </div>
        </fieldset>
      </form>
      <section v-if="!focus" class="sheet">
        <h2>最近的状态变更</h2>
        <p v-if="!data.actions.length">暂无变更。</p>
        <div v-for="(item, i) in data.actions" :key="item.requestId + item.newStatus" class="row">
          <div>
            账号 #{{ item.userId }} · {{ statusLabels[item.newStatus] }} · 经办 #{{ item.actorId }}
            <p>{{ displayTime(item.createdAt) }} · {{ item.reason }}</p>
          </div>
          <button
            :disabled="edited || busy"
            v-if="
              item.newStatus === 'DISABLED' &&
              !data.actions.slice(0, i).some((v) => v.userId === item.userId) &&
              item.userId !== session.user?.id
            "
            @click="choose(item.requestId, '恢复账号 #' + item.userId, true)"
          >
            恢复登录
          </button>
        </div>
      </section>
    </template>
  </main>
</template>
