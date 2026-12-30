<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { appealAccessApi } from './appeal-access-api'
import {
  appealDecisionApi,
  decisionPolicy,
  outcomeLabels,
  validDecisionExplanation,
  type DecisionOutcome,
  type DecisionBody,
} from './appeal-decision-api'
import { usePageRead } from '../competition/moderation/usePageRead'
import { useReviewWrite } from '../resume/useReviewWrite'
import ReviewWriteControls from '../resume/ReviewWriteControls.vue'
import ReadState from '../competition/moderation/ReadState.vue'
import { formatTime } from '../competition/moderation/actionKeys'
import '../resume/resume.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? '')),
  selected = ref<DecisionOutcome | ''>(''),
  note = ref(''),
  discard = ref(false),
  prepared = ref(false)
// Use only task metadata here. Never copy the private appeal reason into a public-to-parties explanation.
const read = usePageRead(async () => ({ task: (await appealAccessApi.detail(id.value)).task }), {
  private: true,
  reviewer: true,
  key: () => id.value,
})
const { data, session, loading, error, status, reviewer } = read
const command = useReviewWrite(
  () => `${id.value}:${session.user?.id}:${session.authGeneration}`,
  (code, message) => {
    data.value = null
    prepared.value = false
    status.value = code
    error.value = message
  },
)
watch(
  [id, () => session.user?.id, () => session.authGeneration],
  () => {
    selected.value = ''
    note.value = ''
    discard.value = false
    prepared.value = false
  },
  { flush: 'sync' },
)
watch(data, (v) => {
  if (v) prepared.value = true
})
watch([selected, note], () => {
  if (!command.state.busy && !command.state.uncertain) command.state.confirmed = false
})
const locked = computed(
  () =>
    loading.value ||
    command.state.busy ||
    command.state.uncertain ||
    command.state.blocked ||
    command.state.done ||
    !!error.value,
)
async function reread() {
  if (loading.value || command.state.busy) return
  data.value = null
  prepared.value = false
  discard.value = false
  selected.value = ''
  note.value = ''
  command.reset()
  await read.reload()
}
function requestRead() {
  if (selected.value || note.value || command.state.uncertain) discard.value = true
  else void reread()
}
async function perform() {
  if (
    locked.value ||
    !prepared.value ||
    !selected.value ||
    !validDecisionExplanation(note.value) ||
    !command.state.confirmed
  )
    return
  const target = id.value,
    body: DecisionBody = {
      policyVersion: decisionPolicy,
      outcome: selected.value,
      explanation: note.value,
      confirmed: true,
    }
  data.value = null
  await command.run(async (key) => {
    const receipt = await appealDecisionApi.decide(target, body, key)
    return `结案回执已确认：${outcomeLabels[receipt.outcome]}（${formatTime(receipt.decidedAt)}）。原正文访问已关闭；此回执不授予重新读取权限。`
  })
}
</script>
<template>
  <div class="page-container account-page resume-page">
    <h1>提交申诉结案</h1>
    <p>任务 {{ id }}</p>
    <p>
      仅当前获授权的独立领取人可提交。结案不可普通改写；维持规则不强制展示，停止展示不删除原评分，也不认定造假。
    </p>
    <ElButton :disabled="loading || command.state.busy" @click="requestRead"
      >重新核对结案权限</ElButton
    >
    <section v-if="discard" class="form-card" role="alert">
      <p>重读会放弃本页输入和原请求恢复记录，不会撤销服务器可能已保存的结案。</p>
      <ElButton @click="reread">确认放弃并重新读取</ElButton
      ><ElButton @click="discard = false">保留本页状态</ElButton>
    </section>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      :forbidden="!!session.user && !reviewer"
      @retry="session.user ? requestRead() : read.retry()"
    >
      <section v-if="prepared || command.state.done" class="form-card resume-content">
        <form v-if="!command.state.done" class="resume-form" @submit.prevent="perform">
          <fieldset :disabled="locked">
            <legend>人工核对后的结案结果</legend>
            <label
              >结案结果<select v-model="selected" class="native-control" aria-label="结案结果">
                <option value="" disabled>请选择结果</option>
                <option v-for="(label, value) in outcomeLabels" :key="value" :value="value">
                  {{ label }}
                </option>
              </select></label
            >
            <p>
              处理说明会同时向申诉人和原评价作者展示。请独立撰写并脱敏，不复制私有申诉理由、身份、联系方式或材料。页面不会自动填写说明。
            </p>
            <label
              >双方可见的处理说明（1～1000字）<textarea
                v-model="note"
                class="native-control"
                rows="6"
                aria-label="双方可见的处理说明"
                aria-describedby="decision-count"
              />
            </label>
            <p id="decision-count">{{ Array.from(note).length }} / 1000 字</p>
            <p v-if="note && !validDecisionExplanation(note)" role="alert">
              请填写非空白、最多1000字且无无效字符的说明。
            </p>
          </fieldset>
          <ReviewWriteControls
            :command="command"
            :disabled="locked || !selected || !validDecisionExplanation(note)"
            label="确认提交结案"
            confirmation="我已核对结果及双方可见说明，确认结案不可普通改写且停止审核正文访问"
            @confirm="command.state.confirmed = $event"
            @perform="perform"
          />
        </form>
        <ReviewWriteControls v-else :command="command" label="确认提交结案" confirmation="" />
      </section>
    </ReadState>
    <nav class="resume-link-nav">
      <RouterLink to="/admin/review-appeal-tasks" class="text-link">返回申诉审核任务</RouterLink>
    </nav>
  </div>
</template>
