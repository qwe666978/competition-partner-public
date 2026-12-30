<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { usePageRead } from '../moderation/usePageRead'
import ReadState from '../moderation/ReadState.vue'
import { actionKeys, formatTime, publicationLabel } from '../moderation/actionKeys'
import { publicationApi } from './api'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const reason = ref(''),
  confirmed = ref(false),
  busy = ref(false),
  feedback = ref(''),
  conflict = ref(false),
  saved = ref(false),
  keys = actionKeys()
const { session, data, loading, error, status, reviewer, capture, current, reload, retry } =
  usePageRead(() => publicationApi.detail(id.value), {
    private: true,
    reviewer: true,
    key: () => id.value,
  })
watch([() => session.user?.id, () => session.authGeneration, id], () => {
  reason.value = ''
  confirmed.value = false
  busy.value = false
  feedback.value = ''
  conflict.value = false
  saved.value = false
  keys.clear()
})
async function readCurrent() {
  const snapshot = capture()
  await reload()
  if (current(snapshot) && !error.value) {
    conflict.value = false
    confirmed.value = false
    saved.value = false
  }
}
async function submit() {
  if (
    !data.value ||
    !reviewer.value ||
    busy.value ||
    conflict.value ||
    saved.value ||
    !confirmed.value ||
    !reason.value.trim()
  )
    return
  const snapshot = capture(),
    action = data.value.publicationStatus === 'ARCHIVED' ? 'release' : 'archive'
  const body = {
    expectedPublicationVersion: data.value.publicationVersion,
    expectedRevisionId: data.value.currentRevisionId,
    expectedContentVersion: data.value.contentVersion,
    reason: reason.value.trim(),
  }
  busy.value = true
  feedback.value = ''
  try {
    await publicationApi.change(id.value, action, body, keys.forRequest(action, id.value, body))
    if (!current(snapshot)) return
    saved.value = true
    await reload()
    if (current(snapshot))
      feedback.value = error.value
        ? '处理已保存，但最新状态未能读取，请刷新查看，不要重复提交。'
        : action === 'archive'
          ? '已归档，公开入口停止展示。'
          : '已解除归档，仍暂停公开；必须重新提交并通过审核才恢复。'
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
        <h1>赛事公开管理 #{{ id }}</h1>
        <p>公开状态和内容审核分开。归档不删除历史，解除归档不会直接恢复公开。</p>
      </div>
      <ElButton :disabled="busy" @click="readCurrent">读取最新状态</ElButton>
    </div>
    <RouterLink to="/admin/competition-publication" class="text-link">返回公开管理</RouterLink>
    <FeedbackAlert :message="feedback" :type="saved ? (error ? 'warning' : 'success') : 'error'" />
    <ReadState
      :loading="loading || session.loading || !session.initialized"
      :login="!session.user && !session.error"
      :forbidden="!!session.user && !reviewer"
      :error="error || session.error"
      :status="status"
      @retry="session.user ? readCurrent() : retry()"
    >
      <section v-if="data" class="form-card">
        <h2>{{ data.title }}</h2>
        <p>
          {{ publicationLabel(data.publicationStatus) }} · 管理版本{{ data.publicationVersion }}
        </p>
        <form class="publication-form" @submit.prevent="submit">
          <label for="publication-reason">处理说明（会通过通知发给投稿人）</label>
          <p>请写明事实和处理原因，不要包含举报人身份、联系方式或私有材料。</p>
          <textarea
            id="publication-reason"
            v-model="reason"
            required
            maxlength="800"
            rows="4"
            :disabled="busy || conflict || saved"
          />
          <label
            ><input
              v-model="confirmed"
              type="checkbox"
              :disabled="busy || conflict || saved"
            />我已核对本次状态与内容版本，了解解除归档后仍需重新审核</label
          >
          <ElButton
            type="primary"
            native-type="submit"
            :loading="busy"
            :disabled="!confirmed || !reason.trim() || conflict || saved"
            >{{
              data.publicationStatus === 'ARCHIVED' ? '解除归档并等待复审' : '归档并停止公开'
            }}</ElButton
          >
        </form>
        <h3>公开管理记录</h3>
        <ol>
          <li v-for="event in data.events" :key="event.version">
            <p>
              {{ publicationLabel(event.fromStatus) }} → {{ publicationLabel(event.toStatus) }} ·
              {{ formatTime(event.createdAt) }}
            </p>
            <p>{{ event.reason }}</p>
          </li>
        </ol>
      </section>
    </ReadState>
  </div>
</template>
<style scoped>
.publication-form {
  display: grid;
  gap: 12px;
  margin: 24px 0;
}
textarea {
  width: 100%;
  box-sizing: border-box;
  font: inherit;
  padding: 12px;
  border: 1px solid #d9e0ec;
  border-radius: 8px;
}
li p {
  overflow-wrap: anywhere;
  white-space: pre-wrap;
}
</style>
