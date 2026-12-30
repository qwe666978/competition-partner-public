<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, RouterLink } from 'vue-router'
import { ElButton } from 'element-plus'
import { appealAccessApi, accessPolicy, type AuthorizationBody } from './appeal-access-api'
import { ApiError } from '../../api/http'
import { appealDecisionApi, outcomeLabels, type PartyDecision } from './appeal-decision-api'
import { usePublicResumeEditor } from '../resume/usePublicResumeEditor'
import ReviewWriteControls from '../resume/ReviewWriteControls.vue'
import ReadState from '../competition/moderation/ReadState.vue'
import '../resume/resume.css'
const route = useRoute(),
  team = computed(() => String(route.params.id ?? '')),
  target = computed(() => String(route.params.target ?? ''))
const allowReview = ref(false)
const editor = usePublicResumeEditor(
  async () => {
    const t = team.value,
      u = target.value
    const [settings, decision] = await Promise.all([
      appealAccessApi.authorization(t, u),
      appealDecisionApi.received(t, u).catch((e) => {
        if (e instanceof ApiError && e.status === 404) return null
        throw e
      }),
    ])
    return { ...settings, decision: decision as PartyDecision | null }
  },
  () => `${team.value}:${target.value}`,
  (): boolean =>
    !editor.command.state.done &&
    !!editor.data.value &&
    allowReview.value !== editor.data.value.allowReview,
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
watch(data, (current) => {
  if (current) allowReview.value = current.allowReview
})
watch(
  [team, target, () => session.user?.id, () => session.authGeneration],
  () => {
    allowReview.value = false
  },
  { flush: 'sync' },
)
watch(allowReview, () => {
  if (!command.state.uncertain && !command.state.busy) command.state.confirmed = false
})
async function perform() {
  if (
    locked.value ||
    !data.value ||
    !command.state.confirmed ||
    (data.value.decision && allowReview.value)
  )
    return
  const t = team.value,
    u = target.value,
    body: AuthorizationBody = {
      policyVersion: accessPolicy,
      expectedVersion: data.value.version,
      allowReview: allowReview.value,
      confirmed: true,
    }
  await command.run(async (key) => {
    await appealAccessApi.save(t, u, body, key)
    return '本次审核授权操作回执已确认。回执不是当前状态，请重新读取当前设置核对。'
  })
}
</script>
<template>
  <div class="page-container account-page resume-page">
    <h1>申诉审核授权</h1>
    <p>团队 #{{ team }} · 合作对象 #{{ target }}</p>
    <p>本授权只涉及这一份已保存的申诉。默认关闭，旧申诉不会自动进入审核队列。</p>
    <ElButton :disabled="loading || command.state.busy" @click="requestRead"
      >重新读取当前设置</ElButton
    >
    <section v-if="discard" class="form-card" role="alert">
      <p>重新读取会放弃本页选择、确认和原请求恢复记录，不会撤销服务器可能已保存的授权。</p>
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
        <form v-if="data && !command.state.done" class="resume-form" @submit.prevent="perform">
          <h2>{{ data.allowReview ? '本次读取：已授权' : '本次读取：未授权' }}</h2>
          <template v-if="data.decision"
            ><h2>任务已结案：{{ outcomeLabels[data.decision.outcome] }}</h2>
            <p>
              上方只表示保存过的历史选择，不再授予访问。可关闭历史授权，不能重新开启或重开结案。
            </p></template
          >
          <p v-else>
            尚无可访问结案结果不代表任务一定未结案。保存的选择不保证当前访问权限，提交时服务器会重新核对。
          </p>
          <p>设置版本 {{ data.version }}。读取不会保存选择，也不会重置申诉提交期限。</p>
          <p v-if="!data.decision">
            授权后，一名非双方的审核员可领取并读取申诉理由、该方向五维和最少成员资格事实。作者私有事实说明、附件和联系方式不在范围内。
          </p>
          <p v-if="!data.decision">
            关闭后停止后续领取和读取，保留原领取人；重新授权仍由原人处理。已经获准返回的内容无法收回。领取不等于审核结论，本页不修改原申诉。
          </p>
          <label class="resume-confirm"
            ><input
              type="checkbox"
              v-model="allowReview"
              :disabled="locked || (!!data.decision && !allowReview)"
            />允许指定独立审核员处理本份申诉</label
          >
          <ReviewWriteControls
            :command="command"
            :disabled="
              locked || data.version >= Number.MAX_SAFE_INTEGER || (!!data.decision && allowReview)
            "
            label="保存审核授权"
            confirmation="我已核对申诉对象、审核范围和选择，确认保存本次审核授权"
            @confirm="command.state.confirmed = $event"
            @perform="perform"
          />
        </form>
        <ReviewWriteControls v-else :command="command" label="保存审核授权" confirmation="" />
      </section>
    </ReadState>
    <nav class="resume-link-nav">
      <RouterLink
        :to="`/account/teams/${team}/received-reviews/${target}/appeal/decision`"
        class="text-link"
        >查询本人申诉处理结果</RouterLink
      >
      <RouterLink :to="`/account/teams/${team}/received-reviews/${target}/appeal`" class="text-link"
        >返回本人申诉</RouterLink
      ><RouterLink :to="`/account/teams/${team}/received-reviews/${target}`" class="text-link"
        >返回收到的五维评价</RouterLink
      >
    </nav>
  </div>
</template>
