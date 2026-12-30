<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { moderationApi } from './api'
import { actionKeys, formatTime, reviewLabel, reviewEventLabel } from './actionKeys'
import { usePageRead } from './usePageRead'
import type { ReviewChecks } from './types'
import ReadState from './ReadState.vue'
import CompetitionSnapshot from './CompetitionSnapshot.vue'
import ReviewDecisionForm from './ReviewDecisionForm.vue'
const route = useRoute(),
  id = computed(() => String(route.params.revisionId ?? ''))
const { session, data, loading, error, status, reviewer, capture, current, reload, retry } =
  usePageRead(() => moderationApi.detail(id.value), {
    private: true,
    reviewer: true,
    key: () => id.value,
  })
const busy = ref(false),
  feedback = ref(''),
  feedbackType = ref<'error' | 'success' | 'warning'>('error'),
  completedAction = ref<'approve' | 'reject' | null>(null),
  conflict = ref(false),
  formGeneration = ref(0)
const keys = actionKeys()
watch([() => session.user?.id, () => session.authGeneration, id, reviewer], () => {
  busy.value = false
  feedback.value = ''
  feedbackType.value = 'error'
  completedAction.value = null
  conflict.value = false
  keys.clear()
  formGeneration.value++
})
async function readCurrent() {
  const snapshot = capture()
  await reload()
  if (!current(snapshot)) return
  if (!error.value) {
    conflict.value = false
    formGeneration.value++
  }
  if (!completedAction.value) return
  if (error.value) {
    feedbackType.value = 'warning'
    feedback.value = '处理操作已成功，但最新状态未能读取。请手动重新读取服务器状态，不要重复提交。'
  } else if (completedAction.value === 'approve') {
    const published =
      data.value?.draft.reviewStatus === 'APPROVED' &&
      data.value.draft.publicationStatus === 'PUBLISHED'
    feedbackType.value = published ? 'success' : 'warning'
    feedback.value = published
      ? '本版本已通过平台审核并公开。'
      : '本次审核操作已成功；赛事公开状态可能已变化，请以当前服务器状态为准。'
  } else {
    feedbackType.value = 'success'
    feedback.value = '本版本已驳回，审核意见已保存。'
  }
}
async function retryRead() {
  if (!session.user) await retry()
  else await readCurrent()
}
async function decide(action: 'approve' | 'reject', input: ReviewChecks | string) {
  if (
    !data.value ||
    busy.value ||
    conflict.value ||
    !reviewer.value ||
    data.value.draft.reviewStatus !== 'PENDING'
  )
    return
  const snapshot = capture(),
    body =
      action === 'approve'
        ? { expectedVersion: data.value.draft.version, checks: input as ReviewChecks }
        : { expectedVersion: data.value.draft.version, reason: input as string }
  busy.value = true
  feedback.value = ''
  feedbackType.value = 'error'
  try {
    await moderationApi.decide(id.value, action, body, keys.forRequest(action, id.value, body))
    if (!current(snapshot)) return
    keys.clear()
    completedAction.value = action
    feedbackType.value = 'success'
    feedback.value = '处理操作已成功，正在读取服务器当前状态。'
    await readCurrent()
  } catch (cause) {
    if (!current(snapshot)) return
    feedback.value = errorMessage(cause)
    if (cause instanceof ApiError && [401, 403, 404, 409].includes(cause.status))
      conflict.value = true
    if (cause instanceof ApiError && cause.status === 0)
      feedback.value += ' 相同请求可使用原标识重试；请先确认服务器状态。'
  } finally {
    if (current(snapshot)) busy.value = false
  }
}
</script>
<template>
  <div class="page-container account-page moderation-page">
    <div class="breadcrumb">
      <RouterLink to="/admin/competition-submissions">待审赛事</RouterLink><span>/</span
      ><span>指定版本审核</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>赛事审核</h1>
        <p>只处理分配给你的指定内容版本。</p>
      </div>
      <ElButton :disabled="busy" @click="readCurrent">读取服务器状态</ElButton>
    </div>
    <FeedbackAlert :message="feedback" :type="feedbackType" />
    <ReadState
      :loading="loading || session.loading || !session.initialized"
      :login="!session.user && !session.error"
      :forbidden="!!session.user && !reviewer"
      :error="error || session.error"
      :status="status"
      @retry="retryRead"
    >
      <section v-if="data" class="form-card">
        <p class="draft-state">
          第{{ data.draft.revisionNo }}版 · {{ reviewLabel(data.draft.reviewStatus) }}
        </p>
        <p v-if="conflict" role="status">
          处理状态已变化，核对输入后请显式重新读取，不能直接覆盖。
        </p>
        <CompetitionSnapshot
          :identity="data.draft.identity"
          :content="data.draft.content"
          :announcement-host="data.draft.announcementHost"
          :registration-host="data.draft.registrationHost"
          :verified-at="data.draft.sourceVerifiedAt"
        />
        <ReviewDecisionForm
          v-if="data.draft.reviewStatus === 'PENDING' && !completedAction"
          :key="`${id}-${formGeneration}`"
          :version="data.draft.version"
          :disabled="conflict || !data.assignedToMe || data.draft.reviewStatus !== 'PENDING'"
          :busy="busy"
          @approve="decide('approve', $event)"
          @reject="decide('reject', $event)"
        />
        <section v-else class="review-decision" role="status">
          <h2>此版本已处理</h2>
          <p>本版本不再等待审核，内容和处理记录已保留。后续修改须由投稿者创建新修订。</p>
        </section>
        <section class="review-history">
          <h2>此版本处理记录</h2>
          <p v-if="!data.events.length">暂无处理记录</p>
          <ol>
            <li v-for="(event, index) in data.events" :key="index">
              {{ reviewEventLabel(event.action) }} · {{ formatTime(event.createdAt) }}
              <p v-if="event.note">{{ event.note }}</p>
            </li>
          </ol>
        </section>
      </section>
    </ReadState>
  </div>
</template>
