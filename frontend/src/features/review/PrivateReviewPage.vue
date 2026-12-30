<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { ApiError } from '../../api/http'
import { useSessionStore } from '../../stores/session'
import { eligibilityApi } from './eligibility-api'
import {
  dimensions,
  scoreLabels as labels,
  privateApi,
  validText,
  type Scores,
  type ReviewBody,
} from './private-api'
import { usePublicResumeEditor } from '../resume/usePublicResumeEditor'
import ReviewWriteControls from '../resume/ReviewWriteControls.vue'
import ReadState from '../competition/moderation/ReadState.vue'
import { formatTime } from '../competition/moderation/actionKeys'
import '../resume/resume.css'
const route = useRoute(),
  team = computed(() => String(route.params.id ?? '')),
  target = computed(() => String(route.params.target ?? '')),
  identity = useSessionStore()
const values = reactive(
    Object.fromEntries(dimensions.map((k) => [k, ''])) as Record<
      (typeof dimensions)[number],
      string
    >,
  ),
  explanation = ref('')
const editor = usePublicResumeEditor(
  async () => {
    const t = team.value,
      u = target.value,
      who = identity.user?.id,
      generation = identity.authGeneration
    const eligibility = await eligibilityApi.read(t, u)
    if (
      t !== team.value ||
      u !== target.value ||
      who !== identity.user?.id ||
      generation !== identity.authGeneration
    )
      throw new ApiError(0, { code: 'STALE_READ', message: '身份或对象已变化。' })
    return {
      eligibility,
      own: eligibility.state === 'ALREADY_REVIEWED' ? await privateApi.read(t, u) : null,
    }
  },
  () => `${team.value}:${target.value}`,
  (): boolean =>
    !editor.command.state.done &&
    (dimensions.some((k) => values[k] !== '') || explanation.value !== ''),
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
const valid = computed(
  () => dimensions.every((k) => /^[1-5]$/.test(values[k])) && validText(explanation.value),
)
watch(
  [team, target, () => identity.user?.id, () => identity.authGeneration],
  () => {
    dimensions.forEach((k) => (values[k] = ''))
    explanation.value = ''
  },
  { flush: 'sync' },
)
watch(data, (current) => {
  if (current) {
    dimensions.forEach((k) => (values[k] = ''))
    explanation.value = ''
  }
})
watch([() => dimensions.map((k) => values[k]).join(','), explanation], () => {
  if (!command.state.uncertain && !command.state.busy) command.state.confirmed = false
})
async function perform() {
  if (
    locked.value ||
    !valid.value ||
    !command.state.confirmed ||
    !data.value?.eligibility.submissionAvailable
  )
    return
  const t = team.value,
    u = target.value,
    body: ReviewBody = {
      policyVersion: 'P10_V1',
      confirmed: true,
      scores: Object.fromEntries(dimensions.map((k) => [k, Number(values[k])])) as Scores,
      explanation: explanation.value,
    }
  await command.run(async (key) => {
    await privateApi.submit(t, u, body, key)
    return '提交回执已确认。请读取本人已保存评价；五维展示须另行授权，事实说明仍私有。'
  })
}
</script>
<template>
  <div class="page-container account-page resume-page">
    <h1>本人私有评价</h1>
    <p>团队 #{{ team }} · 合作对象 #{{ target }}</p>
    <p>五维各1～5分，默认不共享，可在提交后另行授权给本团队该合作对象。事实说明仅本人可见。</p>
    <p>提交后不能普通编辑或撤回；被评价者符合条件时可通过申诉流程提出争议。</p>
    <ElButton :disabled="loading || command.state.busy" @click="requestRead"
      >读取本人已保存评价</ElButton
    >
    <section v-if="discard" class="form-card" role="alert">
      <p>重新读取会放弃当前输入、确认和原请求恢复记录，不会撤销服务器可能已保存的评价。</p>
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
          <template v-if="data.own"
            ><h2>本人已保存的评价</h2>
            <p>提交于 {{ formatTime(data.own.submittedAt) }}</p>
            <dl class="resume-details">
              <template v-for="k in dimensions" :key="k"
                ><dt>{{ labels[k] }}</dt>
                <dd>{{ data.own.scores[k] }} 分</dd></template
              >
            </dl>
            <h3>本人事实说明</h3>
            <p class="team-text">{{ data.own.explanation || '未填写说明' }}</p>
            <RouterLink
              :to="`/account/teams/${team}/reviews/${target}/score-sharing`"
              class="text-link"
              >管理五维展示授权</RouterLink
            ></template
          >
          <form
            v-else-if="
              data.eligibility.state === 'ELIGIBLE' && data.eligibility.submissionAvailable
            "
            class="resume-form"
            @submit.prevent="perform"
          >
            <h2>填写私有评价</h2>
            <p>1分最低，5分最高；请依据实际合作填写，不评价未发生的事项。</p>
            <fieldset :disabled="locked">
              <legend>五维评分（全部必填）</legend>
              <label v-for="k in dimensions" :key="k"
                >{{ labels[k]
                }}<select v-model="values[k]" class="native-control" :aria-label="labels[k]">
                  <option value="" disabled>请选择分数</option>
                  <option v-for="n in 5" :key="n" :value="String(n)">{{ n }} 分</option>
                </select></label
              ><label
                >事实说明（选填，最多1000字）<textarea
                  v-model="explanation"
                  class="native-control"
                  rows="4"
                  aria-label="事实说明"
                />
              </label>
              <p>{{ Array.from(explanation).length }} / 1000 字</p>
              <p v-if="!validText(explanation)" role="alert">
                说明超长或含无效字符，请修改后提交。
              </p>
            </fieldset>
            <ReviewWriteControls
              :command="command"
              :disabled="locked || !valid"
              label="确认提交私有评价"
              confirmation="我已核对五维与对象，确认提交后不能普通编辑或撤回"
              @confirm="command.state.confirmed = $event"
              @perform="perform"
            />
          </form>
          <template v-else
            ><h2>当前不能提交评价</h2>
            <p>请返回评分资格页核对准备、冷静期、截止或功能开放状态。</p></template
          >
        </template>
        <ReviewWriteControls v-else :command="command" label="确认提交私有评价" confirmation="" />
      </section>
    </ReadState>
    <nav class="resume-link-nav">
      <RouterLink to="/account/reviews" class="text-link">返回合作评价</RouterLink>
      <RouterLink :to="`/account/teams/${team}/reviews/${target}/appeal-decision`" class="text-link"
        >查询本人所写评价的申诉结果</RouterLink
      >
      <RouterLink :to="`/account/teams/${team}/reviews/${target}/eligibility`" class="text-link"
        >返回本人评分资格</RouterLink
      >
    </nav>
  </div>
</template>
