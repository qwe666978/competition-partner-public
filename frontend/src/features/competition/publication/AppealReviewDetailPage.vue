<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { appealReviewApi } from './appealReviewApi'
import { usePageRead } from '../moderation/usePageRead'
import ReadState from '../moderation/ReadState.vue'
import { actionKeys, formatTime, publicationLabel } from '../moderation/actionKeys'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const decision = ref(''),
  reason = ref(''),
  confirmed = ref(false),
  busy = ref(false),
  saved = ref(false),
  conflict = ref(false),
  feedback = ref(''),
  keys = actionKeys()
const { data, loading, error, status, session, reviewer, capture, current, reload, retry } =
  usePageRead(() => appealReviewApi.detail(id.value), {
    private: true,
    reviewer: true,
    key: () => id.value,
  })
watch([() => session.user?.id, () => session.authGeneration, id], () => {
  decision.value = ''
  reason.value = ''
  confirmed.value = false
  busy.value = false
  saved.value = false
  conflict.value = false
  feedback.value = ''
  keys.clear()
})
watch(
  () => data.value?.archiveCurrent,
  () => {
    decision.value = data.value?.archiveCurrent ? '' : 'CLOSED_CHANGED'
    confirmed.value = false
  },
)
async function readCurrent() {
  const snapshot = capture()
  await reload()
  if (current(snapshot) && !error.value) {
    conflict.value = false
    saved.value = false
    confirmed.value = false
  }
}
async function submit() {
  if (
    !data.value ||
    data.value.appeal.state !== 'PENDING' ||
    !reviewer.value ||
    busy.value ||
    saved.value ||
    conflict.value ||
    !confirmed.value ||
    !decision.value ||
    !reason.value.trim()
  )
    return
  const snapshot = capture(),
    body = {
      expectedArchiveVersion: data.value.appeal.archiveVersion,
      expectedPublicationVersion: data.value.publicationVersion,
      decision: decision.value,
      reason: reason.value.trim(),
    }
  busy.value = true
  feedback.value = ''
  try {
    await appealReviewApi.decide(id.value, body, keys.forRequest('appeal-decision', id.value, body))
    if (!current(snapshot)) return
    saved.value = true
    await reload()
    if (current(snapshot))
      feedback.value = error.value
        ? '结果已保存，但最新记录未能读取，请刷新，不要重复处理。'
        : '处理结果已保存并通知投稿人。'
  } catch (cause) {
    if (current(snapshot)) {
      feedback.value = errorMessage(cause)
      conflict.value = cause instanceof ApiError && cause.status === 409
    }
  } finally {
    if (current(snapshot)) busy.value = false
  }
}
const labels: Record<string, string> = {
  PENDING: '待处理',
  SUPPORTED: '支持申诉，仍须内容复审',
  REJECTED: '不支持申诉',
  CLOSED_CHANGED: '归档已变化，结束处理',
}
</script>
<template>
  <div class="page-container account-page moderation-page">
    <div class="page-title-row">
      <div>
        <h1>独立复核申诉 #{{ id }}</h1>
        <p>支持只解除归档到暂停公开；当前归档已变化时，只能手动结束本次处理，不判原申诉对错。</p>
      </div>
      <ElButton :disabled="busy" @click="readCurrent">读取最新申诉</ElButton>
    </div>
    <RouterLink to="/admin/archive-appeals" class="text-link">返回申诉队列</RouterLink>
    <FeedbackAlert :message="feedback" :type="saved ? (error ? 'warning' : 'success') : 'error'" />
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      :forbidden="!!session.user && !reviewer"
      @retry="session.user ? readCurrent() : retry()"
    >
      <section v-if="data" class="form-card appeal-review-detail">
        <p>
          赛事 #{{ data.scopeId }} · 归档记录 #{{ data.appeal.archiveVersion }} ·
          {{ publicationLabel(data.publicationStatus) }}
        </p>
        <p>
          {{ labels[data.appeal.state] ?? '状态待确认' }} · 提交于
          {{ formatTime(data.appeal.createdAt) }}
        </p>
        <h2>原归档说明</h2>
        <p class="appeal-text">{{ data.archiveReason }}</p>
        <h2>投稿人申诉</h2>
        <p class="appeal-text">{{ data.appeal.reason }}</p>
        <form v-if="data.appeal.state === 'PENDING'" class="decision-form" @submit.prevent="submit">
          <label for="appeal-decision">复核结果</label
          ><select
            id="appeal-decision"
            v-model="decision"
            :disabled="busy || saved || conflict"
            required
          >
            <option value="">请选择结果</option>
            <template v-if="data.archiveCurrent"
              ><option value="SUPPORTED">支持申诉：解除归档，仍需内容复审</option>
              <option value="REJECTED">不支持申诉：保留归档</option></template
            >
            <option v-else value="CLOSED_CHANGED">归档已变化：结束处理，不判对错</option>
          </select>
          <label for="appeal-decision-reason">处理说明（投稿人可见，最多800字符）</label
          ><textarea
            id="appeal-decision-reason"
            v-model="reason"
            rows="4"
            maxlength="800"
            required
            :disabled="busy || saved || conflict"
          />
          <p>请记录事实和判断依据，不写举报人身份或无关私人信息。不要把平台处理说成官方认证。</p>
          <label
            ><input
              v-model="confirmed"
              type="checkbox"
              :disabled="busy || saved || conflict"
            />我已独立核对申诉和原归档说明，确认本次处理结果</label
          >
          <ElButton
            type="primary"
            native-type="submit"
            :loading="busy"
            :disabled="!confirmed || !decision || !reason.trim() || saved || conflict"
            >保存复核结果</ElButton
          >
        </form>
        <div v-else>
          <h2>处理说明</h2>
          <p class="appeal-text">{{ data.appeal.decisionReason }}</p>
          <p>{{ formatTime(data.appeal.decidedAt) }}</p>
        </div>
      </section>
    </ReadState>
  </div>
</template>
<style scoped>
.decision-form {
  display: grid;
  gap: 12px;
  margin: 24px 0;
}
textarea,
select {
  box-sizing: border-box;
  width: 100%;
  padding: 12px;
  font: inherit;
  border: 1px solid #d9e0ec;
  border-radius: 8px;
}
.appeal-text {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
</style>
