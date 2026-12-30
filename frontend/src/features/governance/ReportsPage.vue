<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { usePageRead } from '../competition/moderation/usePageRead'
import ReadState from '../competition/moderation/ReadState.vue'
import { readData, displayTime } from '../../api/workspace'
import { useConfirmedWrite } from '../../components/useConfirmedWrite'
import {
  kinds,
  states,
  outcomes,
  fields,
  validReference,
  isId,
  type Kind,
  type ReportHistory,
} from './reports'
import '../../styles/workspace.css'
const path = '/me/reports'
const route = useRoute()
const page = ref(1)
const read = usePageRead(() => readData<ReportHistory[]>(path, { page: page.value }), {
  private: true,
  key: () => page.value + ':' + route.fullPath,
})
const { data, session, loading, error, status, retry } = read
const { write, busy, feedback, failed } = useConfirmedWrite(read)
const kind = ref<Kind>('USER'),
  reference = ref(''),
  teamId = ref(''),
  reason = ref(''),
  confirmed = ref(false)
const valid = computed(
  () =>
    validReference(kind.value, reference.value) &&
    (kind.value !== 'REVIEW' || isId(teamId.value)) &&
    !!reason.value.trim() &&
    reason.value.length <= 2000 &&
    confirmed.value,
)
function start() {
  const q = route.query
  kind.value =
    typeof q.kind === 'string' && Object.hasOwn(kinds, q.kind) ? (q.kind as Kind) : 'USER'
  reference.value =
    typeof q.reference === 'string' && validReference(kind.value, q.reference) ? q.reference : ''
  teamId.value =
    kind.value === 'REVIEW' && typeof q.teamId === 'string' && isId(q.teamId) ? q.teamId : ''
  reason.value = ''
  confirmed.value = false
  page.value = 1
  feedback.value = ''
}
watch([() => session.authGeneration, () => route.fullPath], start, { immediate: true })
watch([kind, reference, teamId, reason], () => (confirmed.value = false))
function changeKind() {
  reference.value = ''
  teamId.value = ''
  confirmed.value = false
}
async function submit() {
  if (!valid.value) return
  const body = {
    kind: kind.value,
    reference: reference.value,
    ...(kind.value === 'REVIEW' ? { teamId: teamId.value } : {}),
    reason: reason.value.trim(),
    confirmed: true,
  }
  const ok = await write(path, body, '已提交。可在下方「我的举报」查看进度。', 'POST', false)
  if (ok) {
    reason.value = ''
    confirmed.value = false
    if (page.value === 1) await read.reload()
    else page.value = 1
  }
}
</script>
<template>
  <main class="page-container workspace">
    <h1>举报与处理记录</h1>
    <p>
      发现问题时可以随时提交。仅由与此事无关的审核员领取核查，举报不会自动封号、下架内容或修改评价。
    </p>
    <form v-if="session.user" class="sheet" @submit.prevent="submit">
      <h2>提交举报</h2>
      <fieldset :disabled="busy" class="report-inputs">
        <div class="fields">
          <label class="field"
            >举报类型<select v-model="kind" @change="changeKind">
              <option v-for="(label, k) in kinds" :key="k" :value="k">{{ label }}</option>
            </select></label
          >
          <label class="field"
            >{{ fields[kind]
            }}<input
              v-model.trim="reference"
              required
              :maxlength="kind === 'PUBLIC_RESUME' ? 36 : 19"
              :placeholder="kind === 'PUBLIC_RESUME' ? '履历链接末尾的标识' : '请输入正整数'"
          /></label>
          <label v-if="kind === 'REVIEW'" class="field"
            >团队编号<input v-model.trim="teamId" required maxlength="19" inputmode="numeric"
          /></label>
        </div>
        <p v-if="reference && !validReference(kind, reference)" class="problem">
          请核对{{ fields[kind] }}的格式。
        </p>
        <label class="field"
          >具体情况<textarea
            v-model="reason"
            required
            maxlength="2000"
            rows="5"
            placeholder="请简要说明发生时间、问题和可核对的事实，勿填写密码、联系方式或私密材料。"
          ></textarea>
        </label>
        <small>{{ reason.length }}/2000</small>
        <label class="choice"
          ><input
            v-model="confirmed"
            type="checkbox"
          />我已核对举报对象和内容，同意由领取此任务的审核员查看说明。</label
        >
        <button class="primary" :disabled="!valid" type="submit">
          {{ busy ? '正在提交…' : '提交举报' }}
        </button>
      </fieldset>
    </form>
    <p v-if="feedback" role="status" :class="failed ? 'problem' : 'success'">{{ feedback }}</p>
    <ReadState
      :login="!session.user"
      :loading="loading"
      :error="error"
      :status="status"
      @retry="retry"
    />
    <section v-if="session.user && data && !loading && !error" class="sheet">
      <div class="row">
        <h2>我的举报</h2>
        <button @click="retry" :disabled="busy">刷新记录</button>
      </div>
      <p v-if="!data.length">本页暂无记录。</p>
      <details v-for="item in data" :key="item.id" class="report-history">
        <summary>
          {{ kinds[item.kind] }} · {{ states[item.state] }} · {{ displayTime(item.createdAt) }}
        </summary>
        <p>
          {{ fields[item.kind] }} {{ item.reference }}
          <span v-if="item.teamId"> · 团队 {{ item.teamId }}</span>
        </p>
        <p class="report-text">{{ item.reason }}</p>
        <template v-if="item.outcome"
          ><strong
            >{{ outcomes[item.outcome] }} ·
            {{ item.decidedAt ? displayTime(item.decidedAt) : '' }}</strong
          >
          <p class="report-text">{{ item.explanation }}</p></template
        >
        <small>记录编号 {{ item.id }}</small>
      </details>
      <div v-if="page > 1 || data.length >= 20" class="toolbar">
        <button :disabled="busy || page <= 1" @click="page--">上一页</button>第 {{ page }} 页
        <button :disabled="busy || data.length < 20 || page >= 10000" @click="page++">
          下一页
        </button>
      </div>
    </section>
  </main>
</template>
<style scoped>
.report-inputs {
  border: 0;
  padding: 0;
  margin: 0;
  min-width: 0;
  display: grid;
  gap: 12px;
}
.report-inputs .primary {
  justify-self: start;
}
.report-history {
  padding: 16px 0;
  border-top: 1px solid #e1e7f1;
  overflow-wrap: anywhere;
}
.report-history summary {
  cursor: pointer;
  font-weight: 600;
}
.report-text {
  white-space: pre-wrap;
}
</style>
