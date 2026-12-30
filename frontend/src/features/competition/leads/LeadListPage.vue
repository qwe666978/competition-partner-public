<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { ElButton } from 'element-plus'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { usePageRead } from '../moderation/usePageRead'
import ReadState from '../moderation/ReadState.vue'
import { actionKeys, formatTime } from '../moderation/actionKeys'
import LeadCreateForm from './LeadCreateForm.vue'
import { leadApi } from './api'
import { leadLabel } from './types'
const props = defineProps<{ review?: boolean }>()
const router = useRouter(),
  page = ref(1),
  busy = ref(false),
  feedback = ref(''),
  keys = actionKeys()
const review = computed(() => !!props.review)
const { session, data, loading, error, status, reviewer, capture, current, reload, retry } =
  usePageRead(
    () => {
      if (review.value && !reviewer.value)
        throw new ApiError(403, { code: 'ACCESS_DENIED', message: '无权处理线索' })
      return leadApi.list(review.value, page.value)
    },
    { private: true, key: () => `${review.value}:${page.value}` },
  )
watch([() => session.user?.id, () => session.authGeneration, review], () => {
  busy.value = false
  feedback.value = ''
  page.value = 1
  keys.clear()
})
async function submit(body: { sourceUrl: string; note: string }) {
  if (busy.value || !session.user || review.value) return
  const snapshot = capture()
  busy.value = true
  feedback.value = ''
  try {
    const receipt = await leadApi.create(body, keys.forRequest('create', 'lead', body))
    if (current(snapshot)) await router.push(`/account/competition-leads/${receipt.id}`)
  } catch (cause) {
    if (current(snapshot)) feedback.value = errorMessage(cause)
  } finally {
    if (current(snapshot)) busy.value = false
  }
}
async function claim(id: string, version: number) {
  if (busy.value || !reviewer.value) return
  const snapshot = capture()
  busy.value = true
  feedback.value = ''
  try {
    await leadApi.claim(id, version, keys.forRequest('claim', id, version))
    if (current(snapshot)) await router.push(`/admin/competition-leads/${id}`)
  } catch (cause) {
    if (current(snapshot)) feedback.value = errorMessage(cause)
  } finally {
    if (current(snapshot)) busy.value = false
  }
}
</script>
<template>
  <div class="page-container account-page moderation-page">
    <div class="page-title-row">
      <div>
        <h1>{{ review ? '赛事线索处理' : '我的赛事线索' }}</h1>
        <p>线索处理与赛事发布分开。平台审核不等于官方认证。</p>
      </div>
      <ElButton :disabled="busy" @click="reload">刷新线索</ElButton>
    </div>
    <RouterLink
      v-if="reviewer"
      :to="review ? '/admin/competition-submissions' : '/admin/competition-leads'"
      class="text-link"
      >{{ review ? '返回投稿审核' : '进入线索处理' }}</RouterLink
    >
    <ReadState
      :loading="loading || session.loading || !session.initialized"
      :login="!session.user && !session.error"
      :forbidden="review && !reviewer"
      :error="error || session.error"
      :status="status"
      @retry="retry"
    >
      <FeedbackAlert :message="feedback" />
      <LeadCreateForm
        v-if="!review"
        :key="`${session.user?.id}:${session.authGeneration}`"
        :busy="busy"
        @submit="submit"
      />
      <section class="form-card">
        <h2>{{ review ? '待领取及本人已领取' : '提交记录' }}</h2>
        <p v-if="!data?.items.length" class="empty-state">暂无赛事线索</p>
        <ol v-else class="notification-list">
          <li v-for="item in data.items" :key="item.id">
            <h3>线索 #{{ item.id }} · {{ item.sourceHost }}</h3>
            <p>{{ leadLabel(item.status) }} · {{ formatTime(item.createdAt) }}</p>
            <ElButton
              v-if="review && item.status === 'SUBMITTED'"
              :disabled="busy"
              @click="claim(item.id, item.version)"
              >领取线索</ElButton
            >
            <RouterLink
              v-else
              :to="`${review ? '/admin' : '/account'}/competition-leads/${item.id}`"
              class="text-link"
              >查看线索 #{{ item.id }}</RouterLink
            >
          </li>
        </ol>
        <div v-if="data && (data.page > 1 || data.total > data.size)" class="draft-pagination">
          <ElButton :disabled="page <= 1 || busy" @click="page--">上一页</ElButton
          ><span>第{{ data.page }}页 · 共{{ data.total }}条</span
          ><ElButton :disabled="data.page * data.size >= data.total || busy" @click="page++"
            >下一页</ElButton
          >
        </div>
      </section>
    </ReadState>
  </div>
</template>
