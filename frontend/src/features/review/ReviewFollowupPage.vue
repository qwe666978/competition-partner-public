<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { usePageRead } from '../competition/moderation/usePageRead'
import { readData, displayTime } from '../../api/workspace'
import { useConfirmedWrite } from '../../components/useConfirmedWrite'
import { outcomeLabels, type PartyDecision } from './appeal-decision-api'
import ReadState from '../competition/moderation/ReadState.vue'
import '../../styles/workspace.css'

interface Followup {
  id: string
  closed: boolean
  reviewerAccess: boolean
  notes: {
    id: string
    privateNote: string
    authorized: boolean
    version: number
    createdAt: string
  }[]
  secondReview: {
    statement: string
    authorized: boolean
    version: number
    requestedAt: string
    claimed: boolean
    result: PartyDecision | null
  } | null
}
const route = useRoute()
const path = computed(() => '/me/review-followups/' + encodeURIComponent(String(route.params.id)))
const page = usePageRead(() => readData<Followup>(path.value), {
  private: true,
  key: () => path.value,
})
const { data, error, loading, session, status, retry } = page
const { busy, write, feedback, failed } = useConfirmedWrite(page)
const note = ref(''),
  confirmed = ref(false)
watch([data, path, () => session.authGeneration], () => {
  note.value = ''
  confirmed.value = false
})
watch(note, () => (confirmed.value = false))

async function send() {
  if (!confirmed.value || !note.value.trim() || !data.value) return
  const recheck = data.value.closed
  const body = { confirmed: true, authorized: true, statement: note.value.trim() }
  await write(
    path.value + (recheck ? '/recheck' : '/notes'),
    body,
    recheck ? '已提交独立复核，初次决定在复核结案前仍然有效。' : '已提交补充说明。',
  )
}
async function change(sub: string, record: { authorized: boolean; version: number }) {
  if (
    !globalThis.confirm(
      record.authorized
        ? '撤销这项阅读授权？此后不可继续读取，已发出的内容无法收回。'
        : '重新允许原指定审核员读取并继续处理？',
    )
  )
    return
  await write(
    path.value + sub,
    { authorized: !record.authorized, expectedVersion: record.version, confirmed: true },
    '授权设置已更新。',
    'PUT',
  )
}
</script>
<template>
  <main class="workspace page-container">
    <RouterLink to="/account/reviews">返回合作评价</RouterLink>
    <h1>申诉补充与复核</h1>
    <ReadState
      :login="!session.user"
      :error="error"
      :loading="loading"
      :status="status"
      @retry="retry"
    />
    <p role="status" :class="failed ? 'problem' : 'success'">{{ feedback }}</p>
    <template v-if="data && !loading && !error">
      <section v-if="data.notes.length" class="sheet">
        <h2>已提交的补充说明</h2>
        <div v-for="n in data.notes" :key="n.id" class="row">
          <div>
            {{ n.privateNote }}
            <p>
              {{ displayTime(n.createdAt) }} ·
              {{ n.authorized && data.reviewerAccess ? '已允许原审核员读取' : '当前不允许读取' }}
            </p>
          </div>
          <button
            v-if="!data.closed"
            :disabled="busy || (!n.authorized && !data.reviewerAccess)"
            @click="change('/notes/' + n.id, n)"
          >
            {{ n.authorized ? '撤回此条授权' : '重新授权' }}
          </button>
        </div>
      </section>
      <section v-if="data.secondReview" class="sheet">
        <h2>
          {{
            data.secondReview.result
              ? '复核已结案'
              : !data.secondReview.authorized
                ? '复核授权已撤回'
                : data.secondReview.claimed
                  ? '独立审核员已领取'
                  : '等待独立审核员领取'
          }}
        </h2>
        <p>复核说明 · {{ data.secondReview.statement }}</p>
        <template v-if="data.secondReview.result">
          <h3>{{ outcomeLabels[data.secondReview.result.outcome] }}</h3>
          <p>{{ data.secondReview.result.explanation }}</p>
          <p>{{ displayTime(data.secondReview.result.decidedAt) }}</p>
        </template>
        <button v-else :disabled="busy" @click="change('/recheck', data.secondReview)">
          {{ data.secondReview.authorized ? '撤回复核授权' : '重新授权复核' }}
        </button>
      </section>
      <section v-else class="sheet">
        <h2>{{ data.closed ? '申请一次独立复核' : '追加说明' }}</h2>
        <p v-if="!data.reviewerAccess && !data.closed">
          请先回到原申诉页面，开启该份申诉的审核授权。未授权时不能追加说明。
        </p>
        <form v-else @submit.prevent="send">
          <p v-if="data.closed">
            原结论仍然有效。不同于原审核员的另一位独立审核员可以维持或停止展示，也可以恢复按原授权规则展示。不会改写评分。
          </p>
          <p>
            请勿填写联系方式、密码、证件号码等敏感内容。提交后文字不再编辑，结案前可撤销授权，已发出的内容无法收回。
          </p>
          <fieldset :disabled="busy">
            <label class="field"
              >{{ data.closed ? '复核说明' : '补充说明' }}（1～2000 字）<textarea
                rows="5"
                maxlength="2000"
                v-model="note"
                required
              ></textarea>
            </label>
            <label class="choice"
              ><input type="checkbox" v-model="confirmed" required />{{
                data.closed
                  ? '确认授权另一名独立审核员读取本段、原结论和本次五维评分并作出复核决定'
                  : '确认授权已领取本次申诉的独立审核员读取本段说明'
              }}</label
            >
            <div class="toolbar">
              <button class="primary" :disabled="!confirmed || !note.trim()">
                {{ data.closed ? '提交复核' : '提交补充说明' }}
              </button>
            </div>
          </fieldset>
        </form>
      </section>
      <button :disabled="busy" @click="retry">刷新状态</button>
    </template>
  </main>
</template>
