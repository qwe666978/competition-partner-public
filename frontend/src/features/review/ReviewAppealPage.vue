<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { ApiError } from '../../api/http'
import { useSessionStore } from '../../stores/session'
import {
  appealApi,
  appealPolicy,
  validAppealReason,
  type AppealBody,
  type OwnAppeal,
} from './appeal-api'
import { usePublicResumeEditor } from '../resume/usePublicResumeEditor'
import ReviewWriteControls from '../resume/ReviewWriteControls.vue'
import ReadState from '../competition/moderation/ReadState.vue'
import { formatTime } from '../competition/moderation/actionKeys'
import '../resume/resume.css'
const route = useRoute(),
  team = computed(() => String(route.params.id ?? '')),
  author = computed(() => String(route.params.target ?? '')),
  identity = useSessionStore(),
  reason = ref('')
const editor = usePublicResumeEditor(
  async () => {
    const t = team.value,
      a = author.value,
      who = identity.user?.id,
      auth = identity.authGeneration
    const window = await appealApi.window(t, a)
    if (
      t !== team.value ||
      a !== author.value ||
      who !== identity.user?.id ||
      auth !== identity.authGeneration
    )
      throw new ApiError(0, { code: 'STALE_READ', message: '身份或对象已变化。' })
    let own: OwnAppeal | null = null
    try {
      own = await appealApi.read(t, a)
    } catch (e) {
      if (!(e instanceof ApiError && e.status === 404)) throw e
    }
    return { window, own }
  },
  () => `${team.value}:${author.value}`,
  (): boolean => !editor.command.state.done && reason.value !== '',
)
const { data, session, loading, error, status, command, discard, requestRead, reread, retry } =
  editor
const locked = computed(
  () =>
    loading.value ||
    !!error.value ||
    command.state.busy ||
    command.state.uncertain ||
    command.state.blocked ||
    command.state.done,
)
const stateLabels = {
  NOT_RECORDED: '尚无首次展示记录',
  NOT_YET_OPEN: '尚未进入申诉期',
  PERIOD_OPEN: '当前在申诉期内',
  PERIOD_CLOSED: '申诉期已截止',
}
watch(
  [team, author, () => identity.user?.id, () => identity.authGeneration],
  () => {
    reason.value = ''
  },
  { flush: 'sync' },
)
watch(data, (current) => {
  if (current) reason.value = ''
})
watch(reason, () => {
  if (!command.state.busy && !command.state.uncertain) command.state.confirmed = false
})
async function perform() {
  if (
    locked.value ||
    !validAppealReason(reason.value) ||
    !command.state.confirmed ||
    !data.value?.window.submissionAvailable ||
    data.value.own
  )
    return
  const t = team.value,
    a = author.value,
    body: AppealBody = { policyVersion: appealPolicy, confirmed: true, reason: reason.value }
  await command.run(async (key) => {
    const receipt = await appealApi.submit(t, a, body, key)
    return `申诉提交回执已确认（${formatTime(receipt.submittedAt)}）。请重新读取本人申诉；已保存不代表已受理或审核。`
  })
}
</script>
<template>
  <div class="page-container account-page resume-page">
    <h1>本人的评价申诉</h1>
    <p>团队 #{{ team }} · 评价作者 #{{ author }}</p>
    <p>
      申诉期从服务端首次成功读取五维起算14×24小时，含起点、不含截止。重读或重新授权不会重置日期。
    </p>
    <p>本页不会读取五维或启动计时。作者撤销展示、停用或拉黑不会抹掉已形成的申诉资格。</p>
    <ElButton :disabled="loading || command.state.busy" @click="requestRead"
      >重新读取申诉资料</ElButton
    >
    <section v-if="discard" class="form-card" role="alert">
      <p>重新读取会放弃本页输入和原请求恢复记录，不会撤销服务器可能已保存的申诉。</p>
      <ElButton @click="reread">确认放弃并重新读取</ElButton
      ><ElButton @click="discard = false">保留本页状态</ElButton>
    </section>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.user ? requestRead() : retry()"
    >
      <section v-if="data || command.state.done" class="form-card resume-content">
        <template v-if="data && !command.state.done">
          <h2>本次读取的申诉资料</h2>
          <p>
            {{
              stateLabels[data.window.state]
            }}。页面不会自动更新；提交时服务器会重新检查账号、期限和重复记录。
          </p>
          <dl v-if="data.window.firstDisplayedAt" class="resume-details">
            <dt>首次展示</dt>
            <dd>{{ formatTime(data.window.firstDisplayedAt) }}</dd>
            <dt>申诉截止（不含此刻）</dt>
            <dd>{{ formatTime(data.window.closesAt) }}</dd>
          </dl>
          <template v-if="data.own">
            <h2>本人已保存的申诉</h2>
            <p>状态：已提交 · {{ formatTime(data.own.submittedAt) }}</p>
            <p>
              已提交只表示私有保存，不代表已有审核结论；申诉不会自动改变五维展示。审核访问须另行逐份授权。
            </p>
            <RouterLink
              :to="`/account/teams/${team}/received-reviews/${author}/appeal/review-authorization`"
              class="text-link"
              >管理本份申诉审核授权</RouterLink
            >
            <h3>本人申诉理由</h3>
            <p class="team-text appeal-reason">{{ data.own.reason }}</p>
            <RouterLink class="text-link" :to="'/account/review-followups/' + data.own.id"
              >补充说明或申请独立复核</RouterLink
            >
          </template>
          <form
            v-else-if="data.window.submissionAvailable"
            class="resume-form"
            @submit.prevent="perform"
          >
            <h2>填写私有申诉</h2>
            <p>
              仅收文字，默认仅本人可查；保存后可另行授权指定独立审核员读取。同团队同方向仅一次，提交后不能普通编辑或撤回；附件尚未开放，处理结果请在独立结果页查询。
            </p>
            <fieldset :disabled="locked">
              <legend>申诉理由</legend>
              <label
                >理由（必填，1～2000字）<textarea
                  v-model="reason"
                  class="native-control"
                  rows="6"
                  aria-label="申诉理由"
                  aria-describedby="appeal-reason-count"
                />
              </label>
              <p id="appeal-reason-count">{{ Array.from(reason).length }} / 2000 字</p>
              <p v-if="reason && !validAppealReason(reason)" role="alert">
                请填写非空白、最多2000字的理由，去除无效字符。
              </p>
            </fieldset>
            <ReviewWriteControls
              :command="command"
              :disabled="locked || !validAppealReason(reason)"
              label="确认提交私有申诉"
              confirmation="我已核对团队、评价作者和理由，确认提交后不能普通编辑或撤回"
              @confirm="command.state.confirmed = $event"
              @perform="perform"
            />
          </form>
          <p v-else>
            本次读取不提供新提交入口；不据此推断评价作者的当前授权或行为。功能未开放、时间或已保存状态请以服务器重新读取结果为准。
          </p>
        </template>
        <ReviewWriteControls v-else :command="command" label="确认提交私有申诉" confirmation="" />
      </section>
    </ReadState>
    <nav class="resume-link-nav">
      <RouterLink to="/account/reviews" class="text-link">返回合作评价</RouterLink>
      <RouterLink
        :to="`/account/teams/${team}/received-reviews/${author}/appeal/decision`"
        class="text-link"
        >查询本人申诉处理结果</RouterLink
      >
      <RouterLink :to="`/account/teams/${team}/received-reviews/${author}`" class="text-link"
        >返回收到的五维评价</RouterLink
      >
    </nav>
  </div>
</template>
<style scoped>
.appeal-reason {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
</style>
