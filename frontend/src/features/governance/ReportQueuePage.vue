<script setup lang="ts">
import { ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { usePageRead } from '../competition/moderation/usePageRead'
import ReadState from '../competition/moderation/ReadState.vue'
import { readData, displayTime } from '../../api/workspace'
import { useConfirmedWrite } from '../../components/useConfirmedWrite'
import { kinds, outcomes, fields, type Report, type Ticket, type Outcome } from './reports'
import '../../styles/workspace.css'
const path = '/admin/reports'
const page = ref(1),
  mine = ref(false),
  current = ref('')
const read = usePageRead(
  async () => {
    if (current.value)
      return {
        detail: await readData<Report>(path + '/' + encodeURIComponent(current.value)),
        items: [],
      }
    return {
      detail: null,
      items: await readData<Ticket[]>(path, { page: page.value, mine: mine.value }),
    }
  },
  { private: true, reviewer: true, key: () => [mine.value, page.value, current.value].join(':') },
)
const { data, session, reviewer, loading, error, status, retry } = read
const { write, busy, feedback, failed } = useConfirmedWrite(read)
const outcome = ref<Outcome | ''>(''),
  explanation = ref(''),
  confirmed = ref(false)
function queue(assigned: boolean) {
  current.value = ''
  mine.value = assigned
  page.value = 1
  feedback.value = ''
}
watch(
  () => session.authGeneration,
  () => queue(false),
)
watch(data, () => {
  outcome.value = ''
  explanation.value = ''
  confirmed.value = false
})
watch([outcome, explanation], () => (confirmed.value = false))
async function claim(id: string) {
  if (!globalThis.confirm('确认自己与这份举报无关，并由本人独立核查？')) return
  if (
    await write(
      path + '/' + encodeURIComponent(id) + '/claim',
      { confirmed: true },
      '已领取。',
      'POST',
      false,
    )
  ) {
    queue(true)
    current.value = id
  }
}
async function decide() {
  if (!data.value?.detail || !outcome.value || !explanation.value.trim() || !confirmed.value) return
  if (
    await write(
      path + '/' + encodeURIComponent(current.value) + '/decision',
      { outcome: outcome.value, explanation: explanation.value.trim(), confirmed: true },
      '已结案。',
      'POST',
      false,
    )
  ) {
    queue(true)
    feedback.value = '举报处理已记录，提交人可查看说明。'
  }
}
</script>
<template>
  <main class="page-container workspace">
    <RouterLink to="/admin/overview">返回审核工作台</RouterLink>
    <h1>举报处理</h1>
    <p>领取前只显示任务编号、类型和时间。如有利益关系请勿领取。结案后不再提供详情。</p>
    <div v-if="reviewer" class="toolbar">
      <button v-if="current" @click="queue(true)" :disabled="busy">返回我领取的举报</button>
      <template v-else>
        <button
          :aria-pressed="!mine"
          :class="{ primary: !mine }"
          @click="queue(false)"
          :disabled="busy"
        >
          待领取
        </button>
        <button
          :aria-pressed="mine"
          :class="{ primary: mine }"
          @click="queue(true)"
          :disabled="busy"
        >
          我领取的举报
        </button>
        <button @click="retry" :disabled="loading || busy">刷新队列</button>
      </template>
    </div>
    <ReadState
      :login="!session.user"
      :loading="loading"
      :error="error"
      :status="status"
      @retry="retry"
    />
    <p v-if="session.user && !reviewer">需要审核权限。</p>
    <p v-if="feedback" role="status" :class="failed ? 'problem' : 'success'">{{ feedback }}</p>
    <template v-if="reviewer && data && !loading && !error">
      <section class="sheet" v-if="!current">
        <h2>{{ mine ? '我领取的举报' : '待领取' }}</h2>
        <p v-if="!data.items.length">本页暂无任务。</p>
        <div class="row" v-for="item in data.items" :key="item.id">
          <div>
            <strong>{{ kinds[item.kind] }} · {{ displayTime(item.createdAt) }}</strong>
            <p>任务 {{ item.id }}</p>
          </div>
          <button v-if="mine" @click="current = item.id" :disabled="busy">查看举报</button>
          <button v-else @click="claim(item.id)" :disabled="busy">独立领取</button>
        </div>
        <div class="toolbar" v-if="page > 1 || data.items.length >= 20">
          <button :disabled="busy || page <= 1" @click="page--">上一页</button>第 {{ page }} 页
          <button :disabled="busy || data.items.length < 20 || page >= 10000" @click="page++">
            下一页
          </button>
        </div>
      </section>
      <form v-else-if="data.detail" class="sheet" @submit.prevent="decide">
        <h2>
          {{ kinds[data.detail.kind] }} · {{ fields[data.detail.kind] }} {{ data.detail.reference }}
        </h2>
        <p>
          {{ displayTime(data.detail.createdAt) }}
          <span v-if="data.detail.teamId"> · 团队 {{ data.detail.teamId }}</span>
        </p>
        <h3>提交人说明</h3>
        <p class="report-text">{{ data.detail.reason }}</p>
        <p>请独立核实。登记结论不会自动执行处罚，需要跟进的事项请走相应的管理流程。</p>
        <fieldset :disabled="busy">
          <legend>处理结果</legend>
          <div class="toolbar">
            <label v-for="(label, k) in outcomes" :key="k"
              ><input type="radio" v-model="outcome" :value="k" />{{ label }}</label
            >
          </div>
          <label class="field"
            >提交人可见的处理说明<textarea
              required
              v-model="explanation"
              maxlength="1000"
              rows="4"
              placeholder="说明核查依据及下一步，不填写当事人私密资料。"
            ></textarea>
          </label>
          <div class="toolbar">
            <label
              ><input
                v-model="confirmed"
                type="checkbox"
              />我已核实并确认结案，结论不能直接修改。</label
            >
            <button class="primary" :disabled="!outcome || !confirmed || !explanation.trim()">
              确认结案
            </button>
          </div>
        </fieldset>
      </form>
    </template>
  </main>
</template>
<style scoped>
.report-text {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  line-height: 1.85;
}
</style>
