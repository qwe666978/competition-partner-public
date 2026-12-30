<script setup lang="ts">
import { ref, watch } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { ElButton } from 'element-plus'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { errorMessage } from '../../../api/http'
import { moderationApi } from './api'
import { actionKeys, formatTime } from './actionKeys'
import { usePageRead } from './usePageRead'
import ReadState from './ReadState.vue'
import type { ReviewItem } from './types'
const page = ref(1),
  router = useRouter(),
  busy = ref<string | null>(null),
  feedback = ref('')
const keys = actionKeys()
const { session, data, loading, error, status, reviewer, capture, current, reload, retry } =
  usePageRead(() => moderationApi.queue(page.value), {
    private: true,
    reviewer: true,
    key: () => page.value,
  })
watch([() => session.user?.id, () => session.authGeneration, reviewer], () => {
  keys.clear()
  busy.value = null
  feedback.value = ''
  page.value = 1
})
async function claim(item: ReviewItem) {
  if (busy.value || !reviewer.value) return
  const snapshot = capture(),
    body = { expectedVersion: item.version }
  busy.value = item.revisionId
  feedback.value = ''
  try {
    await moderationApi.claim(
      item.revisionId,
      item.version,
      keys.forRequest('claim', item.revisionId, body),
    )
    if (!current(snapshot)) return
    keys.clear()
    await router.push(`/admin/competition-submissions/${item.revisionId}`)
  } catch (cause) {
    if (current(snapshot)) feedback.value = errorMessage(cause) + ' 请重新读取队列确认当前分配。'
  } finally {
    if (current(snapshot)) busy.value = null
  }
}
</script>
<template>
  <div class="page-container account-page moderation-page">
    <div class="page-title-row">
      <div>
        <span class="eyebrow">审核工作台</span>
        <h1>待审赛事</h1>
        <p>先领取再查看内容；不能审核自己的投稿。</p>
      </div>
      <ElButton :disabled="!!busy" @click="reload">刷新队列</ElButton>
    </div>
    <RouterLink v-if="reviewer" to="/admin/overview" class="text-link">审核工作台</RouterLink>
    <ReadState
      :loading="loading || session.loading || !session.initialized"
      :login="!session.user && !session.error"
      :forbidden="!!session.user && !reviewer"
      :error="error || session.error"
      :status="status"
      @retry="retry"
    >
      <section class="form-card">
        <FeedbackAlert :message="feedback" />
        <div v-if="!data?.items.length" class="empty-state">
          <h2>暂无可领取的待审投稿</h2>
          <p>这里只显示未领取或已由你领取的待审任务。</p>
        </div>
        <table v-else class="draft-table">
          <caption>
            待审投稿，共{{
              data.total
            }}条
          </caption>
          <thead>
            <tr>
              <th>标题</th>
              <th>版本与提交时间</th>
              <th>分配</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in data.items" :key="item.revisionId">
              <td>{{ item.title }}</td>
              <td>
                第{{ item.revisionNo }}版<small>{{ formatTime(item.submittedAt) }}</small>
              </td>
              <td>{{ item.assignedToMe ? '由我审核' : '尚未领取' }}</td>
              <td>
                <RouterLink
                  v-if="item.assignedToMe"
                  :to="`/admin/competition-submissions/${item.revisionId}`"
                  class="text-link"
                  >查看审核</RouterLink
                ><ElButton
                  v-else
                  :disabled="!!busy"
                  :loading="busy === item.revisionId"
                  @click="claim(item)"
                  >领取审核</ElButton
                >
              </td>
            </tr>
          </tbody>
        </table>
        <div v-if="data && (data.page > 1 || data.total > data.size)" class="draft-pagination">
          <ElButton :disabled="page <= 1 || !!busy" @click="page--">上一页</ElButton
          ><span>第{{ data.page }}页 · 共{{ data.total }}条</span
          ><ElButton :disabled="data.page * data.size >= data.total || !!busy" @click="page++"
            >下一页</ElButton
          >
        </div>
      </section>
    </ReadState>
  </div>
</template>
