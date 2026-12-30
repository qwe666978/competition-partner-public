<script setup lang="ts">
import { ref, computed, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { usePageRead } from '../competition/moderation/usePageRead'
import { readData, displayTime } from '../../api/workspace'
import { useConfirmedWrite } from '../../components/useConfirmedWrite'
import { outcomeLabels, type DecisionOutcome, type PartyDecision } from './appeal-decision-api'
import ReadState from '../competition/moderation/ReadState.vue'
import { dimensions } from './summary'
import '../../styles/workspace.css'
interface Item {
  id: string
  requestedAt: string
  claimed: boolean
}
interface Detail {
  statement: string
  firstDecision: PartyDecision
  scores: { dimension: keyof typeof dimensions; score: number }[]
  version: number
}
const root = '/admin/review-rechecks'
const current = ref(''),
  index = ref(1)
const read = usePageRead(
  async () => {
    if (current.value)
      return {
        detail: await readData<Detail>(root + '/' + encodeURIComponent(current.value)),
        items: [],
      }
    return { detail: null, items: await readData<Item[]>(root, { page: index.value }) }
  },
  { private: true, reviewer: true, key: () => current.value + ':' + index.value },
)
const { data, session, error, reviewer, loading, status, retry } = read
const { write, busy, feedback, failed } = useConfirmedWrite(read)
const selected = computed(() => data.value?.detail)
const outcome = ref<DecisionOutcome | ''>(''),
  explanation = ref(''),
  confirmed = ref(false)
watch([selected, () => session.authGeneration], () => {
  outcome.value = ''
  explanation.value = ''
  confirmed.value = false
})
watch([outcome, explanation], () => (confirmed.value = false))
watch(
  () => session.authGeneration,
  () => {
    current.value = ''
    index.value = 1
  },
)
async function claim(id: string) {
  if (!globalThis.confirm('确认你与此案无关且未参与原处理，领取后仅由你负责复核？')) return
  await write(
    root + '/' + encodeURIComponent(id) + '/claim',
    { confirmed: true },
    '已领取，可打开复核内容。',
  )
}
async function decide() {
  if (!selected.value || !outcome.value || !explanation.value.trim() || !confirmed.value) return
  const id = current.value
  const input = {
    outcome: outcome.value,
    explanation: explanation.value.trim(),
    confirmed: true,
    expectedVersion: selected.value.version,
  }
  // 结案会立刻关闭详情权限，重新读取时回到列表。
  const identity = read.capture()
  const ok = await write(
    root + '/' + encodeURIComponent(id) + '/decision',
    input,
    '复核已结案。',
    'POST',
    false,
  )
  if (ok && read.current(identity)) {
    current.value = ''
    failed.value = false
    feedback.value = '复核已结案，双方可查看最新处理结果。'
  }
}
</script>
<template>
  <main class="page-container workspace">
    <RouterLink to="/admin/review-appeal-tasks">返回初次审核</RouterLink>
    <h1>独立复核</h1>
    <p>原审核员、当事人和参与本队的成员不可领取。仅在授权有效时查阅此次复核所需信息。</p>
    <div class="toolbar">
      <button v-if="current" :disabled="busy" @click="current = ''">返回复核队列</button
      ><button v-if="reviewer" :disabled="busy || loading" @click="retry">重新读取</button>
    </div>
    <ReadState
      :login="!session.user"
      :loading="loading"
      :status="status"
      :error="error"
      @retry="retry"
    />
    <p v-if="session.user && !reviewer">需要审核权限。</p>
    <p v-if="feedback" role="status" :class="failed ? 'problem' : 'success'">{{ feedback }}</p>
    <template v-if="reviewer && data && !loading && !error">
      <section v-if="!current" class="sheet">
        <h2>待处理任务</h2>
        <p v-if="!data.items.length">本页没有可处理的复核。</p>
        <div v-for="item in data.items" class="row" :key="item.id">
          <div>
            <strong>提交于 {{ displayTime(item.requestedAt) }}</strong>
            <p>任务 {{ item.id }}</p>
          </div>
          <button v-if="item.claimed" @click="current = item.id">查看复核内容</button
          ><button v-else :disabled="busy" @click="claim(item.id)">独立领取</button>
        </div>
        <div class="toolbar">
          <button :disabled="index === 1 || busy" @click="index--">上一页</button>第 {{ index }} 页
          <button :disabled="data.items.length < 50 || busy" @click="index++">下一页</button>
        </div>
      </section>
      <template v-else-if="selected">
        <section class="sheet">
          <h2>复核说明</h2>
          <p>{{ selected.statement }}</p>
          <h3>初次结论 · {{ outcomeLabels[selected.firstDecision.outcome] }}</h3>
          <p>{{ selected.firstDecision.explanation }}</p>
          <div class="toolbar">
            <strong v-for="d in selected.scores" :key="d.dimension"
              >{{ dimensions[d.dimension] }} {{ d.score }} / 5</strong
            >
          </div>
        </section>
        <form class="sheet" @submit.prevent="decide">
          <h2>复核处理</h2>
          <fieldset :disabled="busy">
            <label class="field"
              >是否允许展示<select v-model="outcome" required>
                <option value="" disabled>选择结果</option>
                <option value="KEEP_RULES">按原授权和时机规则展示（可恢复）</option>
                <option value="HIDE_RECEIVED">停止本方向评分展示及汇总</option>
              </select></label
            >
            <p>恢复仍受作者、公开页和摘要授权限制。原始评分与初次结论均保留。</p>
            <label class="field"
              >双方可见的处理说明<textarea
                v-model="explanation"
                rows="4"
                maxlength="1000"
                placeholder="不得转述私人理由或身份信息"
                required
              ></textarea>
            </label>
            <div class="toolbar">
              <label
                ><input
                  v-model="confirmed"
                  type="checkbox"
                />我已复核，确认结案且不再改写本次决定</label
              >
              <button class="primary" :disabled="!confirmed || !outcome || !explanation.trim()">
                提交复核结论
              </button>
            </div>
          </fieldset>
        </form></template
      ></template
    >
  </main>
</template>
