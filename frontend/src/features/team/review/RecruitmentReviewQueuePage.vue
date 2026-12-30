<script setup lang="ts">
import { ref, watch } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { ElButton } from 'element-plus'
import { recruitmentReviewApi, type RecruitmentReviewItem } from './api'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { actionKeys, formatTime } from '../../competition/moderation/actionKeys'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import '../team.css'

const router = useRouter(),
  page = ref(1),
  busy = ref<string | null>(null),
  saved = ref<string | null>(null),
  conflict = ref(false),
  deniedStatus = ref(0),
  feedback = ref(''),
  feedbackType = ref<'error' | 'warning' | 'success'>('error'),
  keys = actionKeys()
const { session, data, loading, error, status, reviewer, capture, current, reload, retry } =
  usePageRead(() => recruitmentReviewApi.queue(page.value), {
    private: true,
    reviewer: true,
    key: () => page.value,
  })
watch([() => session.user?.id, () => session.authGeneration, reviewer], () => {
  page.value = 1
  busy.value = saved.value = null
  conflict.value = false
  deniedStatus.value = 0
  feedback.value = ''
  keys.clear()
})
async function readCurrent() {
  if (busy.value) return
  const snapshot = capture()
  await reload()
  if (current(snapshot) && !error.value) {
    saved.value = null
    conflict.value = false
    deniedStatus.value = 0
    feedback.value = ''
  }
}
async function claim(item: RecruitmentReviewItem) {
  if (
    !reviewer.value ||
    !session.user ||
    busy.value ||
    saved.value ||
    conflict.value ||
    deniedStatus.value ||
    loading.value ||
    item.claimed ||
    !Number.isSafeInteger(item.reviewVersion) ||
    item.reviewVersion <= 0
  )
    return
  const snapshot = capture(),
    body = { expectedVersion: item.reviewVersion }
  busy.value = item.id
  feedback.value = ''
  try {
    await recruitmentReviewApi.claim(
      item.id,
      body,
      keys.forRequest('recruitment-claim', item.id, body),
    )
    if (!current(snapshot)) return
    saved.value = item.id
    feedbackType.value = 'success'
    feedback.value = '已领取，正在打开提交快照。'
    try {
      const failure = await router.push(`/admin/team-recruitment-submissions/${item.id}`)
      if (failure) throw new Error('Navigation did not complete')
    } catch {
      if (current(snapshot)) {
        feedbackType.value = 'warning'
        feedback.value = '领取已保存，但页面未能打开。请查看已领取快照或刷新队列，不要重复领取。'
      }
    }
  } catch (cause) {
    if (current(snapshot)) {
      feedbackType.value = 'error'
      feedback.value = errorMessage(cause)
      if (cause instanceof ApiError) {
        conflict.value = cause.status === 409
        if ([401, 403, 404].includes(cause.status)) deniedStatus.value = cause.status
      }
    }
  } finally {
    if (current(snapshot)) busy.value = null
  }
}
function changePage(next: number) {
  if (!busy.value && !saved.value && !conflict.value && !deniedStatus.value && !loading.value)
    page.value = next
}
</script>
<template>
  <div class="page-container account-page moderation-page recruitment-review-queue">
    <div class="breadcrumb">
      <RouterLink to="/admin/competition-submissions">赛事审核</RouterLink><span>/</span
      ><span>招募任务</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>招募审核任务</h1>
        <p>先领取再查看完整快照。领取仅记录分工，不代表招募通过或公开。</p>
      </div>
      <ElButton v-if="reviewer" :disabled="!!busy || loading" @click="readCurrent"
        >刷新招募队列</ElButton
      >
    </div>
    <FeedbackAlert :message="feedback" :type="feedbackType" />
    <ReadState
      :loading="loading || session.loading || !session.initialized"
      :login="!session.user && !session.error"
      :forbidden="!!session.user && !reviewer"
      :error="error || session.error || (deniedStatus ? feedback : '')"
      :status="deniedStatus || status"
      @retry="session.user ? readCurrent() : retry()"
    >
      <section v-if="data" class="form-card">
        <p>
          这里只显示未领取或由你领取的待处理任务；提交人、队长及团队历史成员不能自审，管理员也不例外。
        </p>
        <p v-if="conflict" role="status">领取状态已变化，请刷新队列确认当前分配后再操作。</p>
        <p v-if="saved">
          <RouterLink :to="`/admin/team-recruitment-submissions/${saved}`" class="text-link"
            >查看已领取快照 #{{ saved }}</RouterLink
          >
        </p>
        <div v-if="!data.items.length" class="empty-state">
          <h2>暂无可领取的招募任务</h2>
          <p>任务可能已被领取、撤回或取消；可稍后刷新队列。</p>
        </div>
        <table v-else class="draft-table">
          <caption>
            待处理招募，共
            {{
              data.total
            }}
            条
          </caption>
          <thead>
            <tr>
              <th scope="col">团队与提交</th>
              <th scope="col">版本与提交时间</th>
              <th scope="col">分配</th>
              <th scope="col">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in data.items" :key="item.id">
              <td>
                {{ item.name }}<small>提交 #{{ item.id }} · 团队 #{{ item.teamId }}</small>
              </td>
              <td>
                提交版本 {{ item.submittedVersion }} · 审核版本 {{ item.reviewVersion
                }}<small>{{ formatTime(item.createdAt) }}</small>
              </td>
              <td>{{ item.claimed || saved === item.id ? '由我查阅' : '尚未领取' }}</td>
              <td>
                <RouterLink
                  v-if="item.claimed || saved === item.id"
                  :to="`/admin/team-recruitment-submissions/${item.id}`"
                  class="text-link"
                  >查看领取快照</RouterLink
                ><ElButton
                  v-else
                  :loading="busy === item.id"
                  :disabled="
                    !!busy ||
                    !!saved ||
                    conflict ||
                    !!deniedStatus ||
                    loading ||
                    !Number.isSafeInteger(item.reviewVersion) ||
                    item.reviewVersion <= 0
                  "
                  @click="claim(item)"
                  >领取并查阅</ElButton
                >
              </td>
            </tr>
          </tbody>
        </table>
        <nav class="draft-pagination" aria-label="招募审核任务分页">
          <ElButton
            :disabled="page <= 1 || !!busy || !!saved || conflict || !!deniedStatus || loading"
            @click="changePage(page - 1)"
            >上一页</ElButton
          ><span>第 {{ page }} 页 · 共 {{ data.total }} 条</span
          ><ElButton
            :disabled="
              page * data.size >= data.total ||
              !!busy ||
              !!saved ||
              conflict ||
              !!deniedStatus ||
              loading
            "
            @click="changePage(page + 1)"
            >下一页</ElButton
          >
        </nav>
      </section>
    </ReadState>
  </div>
</template>
