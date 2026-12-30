<script setup lang="ts">
import { ref, watch } from 'vue'
import { ElButton } from 'element-plus'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { usePageRead } from '../moderation/usePageRead'
import ReadState from '../moderation/ReadState.vue'
import { actionKeys, formatTime } from '../moderation/actionKeys'
import { appealApi } from './appealApi'
const props = defineProps<{ id: string; refreshKey: number }>()
const page = ref(1),
  reason = ref(''),
  confirmed = ref(false),
  busy = ref(false),
  saved = ref(false),
  conflict = ref(false),
  feedback = ref(''),
  keys = actionKeys()
const { data, loading, error, status, session, reload, retry, capture, current } = usePageRead(
  () => appealApi.list(props.id, page.value),
  { private: true, key: () => `${props.id}:${props.refreshKey}:${page.value}` },
)
watch(
  () => data.value?.publicationVersion,
  () => {
    confirmed.value = false
  },
)
watch([() => props.id, () => session.user?.id, () => session.authGeneration], () => {
  page.value = 1
  reason.value = ''
  confirmed.value = false
  busy.value = false
  saved.value = false
  conflict.value = false
  feedback.value = ''
  keys.clear()
})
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
    !data.value?.canSubmit ||
    !session.user ||
    busy.value ||
    saved.value ||
    conflict.value ||
    !confirmed.value ||
    !reason.value.trim()
  )
    return
  const snapshot = capture(),
    body = { archiveVersion: data.value.publicationVersion, reason: reason.value.trim() }
  busy.value = true
  feedback.value = ''
  try {
    await appealApi.submit(props.id, body, keys.forRequest('archive-appeal', props.id, body))
    if (!current(snapshot)) return
    saved.value = true
    reason.value = ''
    confirmed.value = false
    await reload()
    if (current(snapshot))
      feedback.value = error.value
        ? '申诉已提交，但记录未能刷新，请重新读取，不要重复提交。'
        : '申诉已记录，提交不会恢复公开。'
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
  SUPPORTED: '支持申诉（仍须内容复审）',
  REJECTED: '不支持申诉',
  CLOSED_CHANGED: '归档已变化，结束处理（不判原申诉对错）',
}
</script>
<template>
  <section class="form-card owner-archive-appeals" aria-label="本人归档申诉">
    <div class="page-title-row">
      <h2>归档申诉</h2>
      <ElButton :disabled="busy" @click="readCurrent">读取申诉记录</ElButton>
    </div>
    <p>
      由未参与原归档的审核员独立复核。提交不恢复公开；支持后仍需重新提交内容审核，不自动超时结案。
    </p>
    <FeedbackAlert :message="feedback" :type="saved ? (error ? 'warning' : 'success') : 'error'" />
    <ReadState
      :loading="loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.user ? readCurrent() : retry()"
    >
      <div v-if="data">
        <form v-if="data.canSubmit" class="appeal-form" @submit.prevent="submit">
          <label :for="`appeal-reason-${id}`">申诉说明（仅文字，最多2000字符）</label>
          <textarea
            :id="`appeal-reason-${id}`"
            v-model="reason"
            rows="4"
            maxlength="2000"
            required
            :disabled="busy || conflict || saved"
          />
          <p>
            针对当前归档记录 #{{
              data.publicationVersion
            }}。请说明事实或补充情况，不填写举报人身份或真实私有材料。
          </p>
          <label
            ><input
              v-model="confirmed"
              type="checkbox"
              :disabled="busy || conflict || saved"
            />我确认提交此归档申诉，了解申诉不直接恢复公开</label
          >
          <ElButton
            type="primary"
            native-type="submit"
            :loading="busy"
            :disabled="!confirmed || !reason.trim() || saved || conflict"
            >提交归档申诉</ElButton
          >
        </form>
        <p v-else>
          当前不能提交新的申诉：仅当前归档记录可申请，同一记录有待处理申诉时不能重复提交。
        </p>
        <p v-if="!data.items.length">暂无归档申诉。</p>
        <ol v-else>
          <li v-for="item in data.items" :key="item.id">
            <p>
              申诉 #{{ item.id }} · 归档记录 #{{ item.archiveVersion }} ·
              {{ labels[item.state] ?? '状态待确认' }} · {{ formatTime(item.createdAt) }}
            </p>
            <p class="appeal-text">{{ item.reason }}</p>
            <p v-if="item.decisionReason" class="appeal-text">
              处理说明：{{ item.decisionReason }}
            </p>
          </li>
        </ol>
        <div class="draft-pagination">
          <ElButton :disabled="page <= 1 || busy" @click="page--">上一页申诉</ElButton
          ><span>第{{ data.page }}页 · 共{{ data.total }}条</span
          ><ElButton :disabled="data.page * data.size >= data.total || busy" @click="page++"
            >下一页申诉</ElButton
          >
        </div>
      </div>
    </ReadState>
  </section>
</template>
<style scoped>
.owner-archive-appeals {
  margin-top: 24px;
}
.appeal-form {
  display: grid;
  gap: 12px;
  margin: 20px 0;
}
textarea {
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
