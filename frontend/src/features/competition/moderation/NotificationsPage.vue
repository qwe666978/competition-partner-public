<script setup lang="ts">
import { ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { ElButton } from 'element-plus'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { errorMessage } from '../../../api/http'
import { useReminders } from '../../notification/reminders'
import { useUnreadStore } from '../../../stores/unread'
import { moderationApi } from './api'
import { formatTime, notificationTarget } from './actionKeys'
import { usePageRead } from './usePageRead'
import ReadState from './ReadState.vue'
const unreadOnly = ref(false)
const pending = ref<{ upper: string; count: number } | null>(null)
const page = ref(1),
  busy = ref<string | null>(null),
  feedback = ref('')
const { session, data, loading, error, status, capture, current, reload, retry } = usePageRead(
  () => moderationApi.notifications(page.value, unreadOnly.value),
  { private: true, key: () => `${page.value}:${unreadOnly.value}` },
)
const unread = useUnreadStore()
const reminders = useReminders()
watch(
  () => reminders.inboxChange,
  () => {
    if (!busy.value && !pending.value && session.user) void reload()
  },
)
watch(
  data,
  (value) => {
    pending.value = null
    if (!value) return
    unread.update(value.unreadCount)
    // 单条已读可能移走这一页的最后一项，回到仍有内容的页。
    if (unreadOnly.value && !value.items.length && page.value > 1 && value.size > 0)
      page.value = Math.max(1, Math.ceil(value.total / value.size))
  },
  { flush: 'sync' },
)
watch([() => session.user?.id, () => session.authGeneration], () => {
  busy.value = null
  feedback.value = ''
  page.value = 1
  unreadOnly.value = false
  pending.value = null
})
function filterUnread(checked: boolean) {
  if (busy.value) return
  unreadOnly.value = checked
  page.value = 1
  feedback.value = ''
  pending.value = null
}
function refreshNotifications() {
  pending.value = null
  feedback.value = ''
  return reload()
}
function askToMarkAll() {
  if (busy.value || loading.value || page.value !== 1 || !data.value?.unreadCount) return
  const upper = data.value.items[0]?.id
  if (upper) pending.value = { upper, count: data.value.unreadCount }
}
async function markRead(id: string, through = false) {
  if (busy.value || loading.value || !session.user) return
  if (through && (pending.value?.upper !== id || data.value?.items[0]?.id !== id)) return
  const snapshot = capture()
  busy.value = through ? 'all' : id
  pending.value = null
  feedback.value = ''
  try {
    if (through) await moderationApi.markThrough(id)
    else await moderationApi.markRead(id)
    if (current(snapshot)) await reload()
  } catch (cause) {
    if (current(snapshot)) feedback.value = errorMessage(cause)
  } finally {
    if (current(snapshot)) busy.value = null
  }
}
watch(page, () => {
  pending.value = null
  feedback.value = ''
  busy.value = null
})
</script>
<template>
  <div class="page-container account-page moderation-page">
    <div class="page-title-row">
      <div>
        <h1>站内通知</h1>
        <p>通知中的链接只用于查看，不会直接审批。</p>
        <p v-if="session.user && reminders.error">自动检查未完成，请在提醒设置中重新读取。</p>
      </div>
      <ElButton :disabled="!!busy || loading" @click="refreshNotifications">刷新通知</ElButton>
    </div>
    <ReadState
      :loading="loading || session.loading || !session.initialized"
      :login="!session.user && !session.error"
      :error="error || session.error"
      :status="status"
      @retry="retry"
      ><section class="form-card">
        <FeedbackAlert :message="feedback" />
        <div v-if="data" class="inbox-tools">
          <div class="inbox-switch" role="group" aria-label="通知范围">
            <button
              type="button"
              :aria-pressed="!unreadOnly"
              :disabled="!!busy"
              @click="filterUnread(false)"
            >
              全部
            </button>
            <button
              type="button"
              :aria-pressed="unreadOnly"
              :disabled="!!busy"
              @click="filterUnread(true)"
            >
              只看未读
            </button>
          </div>
          <span role="status">未读{{ data.unreadCount }}条</span>
          <ElButton
            v-if="page === 1 && (data.unreadCount || busy === 'all') && !pending"
            :disabled="!!busy"
            :loading="busy === 'all'"
            @click="askToMarkAll"
            >全部标为已读</ElButton
          >
        </div>
        <div v-if="pending" class="batch-confirm" role="group" aria-label="确认全部已读">
          <p>
            将当前
            {{ pending.count }} 条未读通知（包括其他页）标为已读？此后收到的新通知会保留未读。
          </p>
          <ElButton @click="pending = null">取消</ElButton>
          <ElButton type="primary" @click="markRead(pending.upper, true)">确认全部已读</ElButton>
        </div>
        <div v-if="!data?.items.length" class="empty-state">
          <h2>{{ unreadOnly ? '没有未读通知' : '暂无通知' }}</h2>
          <p v-if="!unreadOnly">提交和审核结果会保存在这里。</p>
          <ElButton v-else @click="filterUnread(false)">查看全部通知</ElButton>
        </div>
        <ol v-else class="notification-list">
          <li v-for="item in data.items" :key="item.id" :class="{ unread: !item.readAt }">
            <h2>{{ item.title }}</h2>
            <p>{{ item.body }}</p>
            <small>{{ formatTime(item.createdAt) }} · {{ item.readAt ? '已读' : '未读' }}</small>
            <div class="notification-actions">
              <RouterLink
                v-if="notificationTarget(item.targetPath)"
                :to="notificationTarget(item.targetPath)!"
                class="text-link"
                >查看相关事项</RouterLink
              ><ElButton
                v-if="!item.readAt"
                :disabled="!!busy || !!pending"
                :loading="busy === item.id"
                @click="markRead(item.id)"
                >标为已读</ElButton
              >
            </div>
          </li>
        </ol>
        <div v-if="data && data.total > data.size" class="draft-pagination">
          <ElButton :disabled="page <= 1 || !!busy" @click="page--">上一页</ElButton
          ><span>第{{ data.page }}页 · 共{{ data.total }}条</span
          ><ElButton :disabled="data.page * data.size >= data.total || !!busy" @click="page++"
            >下一页</ElButton
          >
        </div>
      </section></ReadState
    >
  </div>
</template>
<style scoped>
.inbox-tools,
.batch-confirm {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
}
.inbox-tools {
  margin-bottom: 18px;
  color: #4b607c;
}
.inbox-switch {
  display: flex;
  border-bottom: 1px solid #dbe4f2;
}
.inbox-switch button {
  background: none;
  border: 0;
  border-bottom: 2px solid transparent;
  color: inherit;
  font: inherit;
  cursor: pointer;
  padding: 10px 14px;
}
.inbox-switch button[aria-pressed='true'] {
  color: #234ecf;
  border-bottom-color: currentColor;
  font-weight: 600;
}
.inbox-tools .el-button {
  margin-left: auto;
}
.batch-confirm {
  background: #f1f5fd;
  padding: 16px;
  margin-bottom: 16px;
  border-radius: 8px;
}
.batch-confirm p {
  margin: 0 auto 0 0;
}
.batch-confirm .el-button {
  margin-left: 0;
}
</style>
