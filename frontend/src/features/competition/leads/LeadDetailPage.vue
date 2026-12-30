<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { usePageRead } from '../moderation/usePageRead'
import ReadState from '../moderation/ReadState.vue'
import { actionKeys, formatTime } from '../moderation/actionKeys'
import { leadApi } from './api'
import { leadLabel, type LeadDecision } from './types'
import LeadDecisionForm from './LeadDecisionForm.vue'
const props = defineProps<{ review?: boolean }>()
const review = computed(() => !!props.review),
  route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const busy = ref(false),
  feedback = ref(''),
  completed = ref(false),
  conflict = ref(false),
  keys = actionKeys()
const { session, data, loading, error, status, reviewer, capture, current, reload, retry } =
  usePageRead(
    () => {
      if (review.value && !reviewer.value)
        throw new ApiError(403, { code: 'ACCESS_DENIED', message: '无权处理线索' })
      return leadApi.detail(review.value, id.value)
    },
    { private: true, key: () => `${review.value}:${id.value}` },
  )
watch([() => session.user?.id, () => session.authGeneration, id, review], () => {
  busy.value = false
  feedback.value = ''
  completed.value = false
  conflict.value = false
  keys.clear()
})
async function readCurrent() {
  const snapshot = capture()
  await reload()
  if (current(snapshot) && !error.value) conflict.value = false
}
async function decide(body: LeadDecision) {
  if (
    busy.value ||
    conflict.value ||
    completed.value ||
    !reviewer.value ||
    !review.value ||
    data.value?.status !== 'IN_REVIEW'
  )
    return
  const snapshot = capture()
  busy.value = true
  feedback.value = ''
  try {
    await leadApi.decide(id.value, body, keys.forRequest('decide', id.value, body))
    if (!current(snapshot)) return
    completed.value = true
    await reload()
    if (current(snapshot))
      feedback.value = error.value
        ? '处理已保存，但最新状态未能读取。请刷新查看，不要重复提交。'
        : '处理结果已保存，站内通知已写入。'
  } catch (cause) {
    if (current(snapshot)) {
      feedback.value = errorMessage(cause)
      conflict.value = cause instanceof ApiError && cause.status === 409
    }
  } finally {
    if (current(snapshot)) busy.value = false
  }
}
</script>
<template>
  <div class="page-container account-page moderation-page">
    <div class="page-title-row">
      <div>
        <h1>赛事线索 #{{ id }}</h1>
        <p>私有线索与处理记录，不是公开赛事或报名证明。</p>
      </div>
      <ElButton :disabled="busy" @click="readCurrent">读取最新状态</ElButton>
    </div>
    <RouterLink :to="`${review ? '/admin' : '/account'}/competition-leads`" class="text-link"
      >返回线索列表</RouterLink
    >
    <FeedbackAlert :message="feedback" :type="completed ? 'success' : 'error'" />
    <ReadState
      :loading="loading || session.loading || !session.initialized"
      :login="!session.user && !session.error"
      :forbidden="review && !reviewer"
      :error="error || session.error"
      :status="status"
      @retry="session.user ? readCurrent() : retry()"
    >
      <section v-if="data" class="form-card lead-detail">
        <h2>{{ leadLabel(data.status) }} · 第{{ data.version }}版</h2>
        <p>提交时间：{{ formatTime(data.createdAt) }}</p>
        <h3>来源（仅文本，未经本站核验）</h3>
        <p>{{ data.sourceHost }}</p>
        <p class="lead-source">{{ data.sourceUrl }}</p>
        <h3>线索说明</h3>
        <p class="lead-note">{{ data.note }}</p>
        <template v-if="data.resolutionNote"
          ><h3>处理说明</h3>
          <p class="lead-note">{{ data.resolutionNote }}</p>
          <p>处理时间：{{ formatTime(data.resolvedAt) }}</p></template
        >
        <RouterLink
          v-if="data.resolvedAvailable && data.resolvedScopeId"
          :to="`/competitions/${data.resolvedScopeId}`"
          class="text-link"
          >查看关联的已审赛事</RouterLink
        >
        <p v-else-if="data.status === 'RESOLVED'">关联赛事当前不可公开查看，处理记录保留。</p>
        <LeadDecisionForm
          v-if="review && data.status === 'IN_REVIEW'"
          :key="`${id}:${data.version}`"
          :version="data.version"
          :busy="busy"
          :disabled="conflict || completed"
          @submit="decide"
        />
        <h3>处理记录</h3>
        <ol>
          <li v-for="event in data.events" :key="event.version">
            {{ leadLabel(event.action) }} · 第{{ event.version }}版 ·
            {{ formatTime(event.createdAt) }}
          </li>
        </ol>
      </section>
    </ReadState>
  </div>
</template>
