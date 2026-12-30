<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { applicationApi, applicationLabel } from './api'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { ApiError, errorMessage } from '../../../api/http'
import { actionKeys, formatTime } from '../../competition/moderation/actionKeys'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const { session, data, loading, error, status, capture, current, reload, retry } = usePageRead(
  () => applicationApi.detail(id.value),
  { private: true, key: () => id.value },
)
const reason = ref(''),
  confirmed = ref(false),
  busy = ref(false),
  blocked = ref(false),
  saved = ref(false),
  feedback = ref(''),
  keys = actionKeys()
watch([id, () => session.user?.id, () => session.authGeneration], () => {
  reason.value = ''
  confirmed.value = false
  busy.value = false
  blocked.value = false
  saved.value = false
  feedback.value = ''
  keys.clear()
})
async function refresh() {
  if (busy.value) return
  const snapshot = capture()
  await reload()
  if (current(snapshot)) {
    blocked.value = false
    confirmed.value = false
  }
}
async function withdraw() {
  if (
    !data.value ||
    data.value.state !== 'PENDING' ||
    loading.value ||
    error.value ||
    !reason.value.trim() ||
    !confirmed.value ||
    busy.value ||
    blocked.value ||
    saved.value
  )
    return
  const snapshot = capture(),
    body = { expectedVersion: data.value.version, reason: reason.value.trim() }
  busy.value = true
  feedback.value = ''
  try {
    await applicationApi.withdraw(
      id.value,
      body,
      keys.forRequest('withdraw-application', id.value, body),
    )
    if (!current(snapshot)) return
    saved.value = true
    await reload()
    if (current(snapshot)) feedback.value = '撤回已保存，历史保留。'
  } catch (cause) {
    if (current(snapshot)) {
      feedback.value = errorMessage(cause)
      blocked.value = cause instanceof ApiError && [401, 403, 404, 409].includes(cause.status)
    }
  } finally {
    if (current(snapshot)) busy.value = false
  }
}
</script>
<template>
  <div class="page-container account-page moderation-page">
    <div class="breadcrumb">
      <RouterLink to="/account/team-applications">我的入队申请</RouterLink><span>/</span
      ><span>申请详情</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>申请详情</h1>
        <p>待处理意向不占席位，不表示已入队或完成官方报名。</p>
      </div>
      <ElButton :disabled="busy || loading" @click="refresh">重新读取申请</ElButton>
    </div>
    <FeedbackAlert :message="feedback" :type="saved ? 'success' : 'error'" />
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="retry"
      ><section v-if="data" class="form-card">
        <h2>申请 #{{ data.id }} · {{ applicationLabel(data.state) }}</h2>
        <p>岗位 {{ data.positionCode }} · 已审内容版本 {{ data.recruitmentVersion }}</p>
        <p>提交 {{ formatTime(data.createdAt) }} · 意向截止 {{ formatTime(data.expiresAt) }}</p>
        <p v-if="data.deadlinePassed && data.state === 'PENDING'">
          截止已过，尚未自动结案；仍可撤回。
        </p>
        <RouterLink v-if="data.recruitmentAvailable" :to="`/teams/${data.teamId}`"
          >查看当前招募（不代表当前可入队）</RouterLink
        >
        <p v-else>该招募当前不可浏览，本人的历史记录保留。</p>
        <p v-if="data.state === 'PENDING' && data.recruitmentCurrent === false" role="status">
          原申请对应的招募当前不可用于入队，不会自动沿用新版。若要按新版申请，请先撤回本次意向，再核对新版岗位并主动申请；历史保留。
        </p>
        <p v-else-if="data.state === 'PENDING' && data.recruitmentCurrent !== true" role="status">
          尚未确认原申请版本是否仍可用，请重新读取后核对。
        </p>
        <h3>申请理由</h3>
        <p class="application-text">{{ data.message }}</p>
        <template v-if="['WITHDRAWN', 'REJECTED', 'ACCEPTED', 'INVALIDATED'].includes(data.state)"
          ><h3>
            {{
              data.state === 'ACCEPTED'
                ? '站内入队记录'
                : data.state === 'INVALIDATED'
                  ? '失效记录'
                  : data.state === 'REJECTED'
                    ? '拒绝记录'
                    : '撤回记录'
            }}
          </h3>
          <p>{{ formatTime(data.closedAt) }}</p>
          <p class="application-text">{{ data.closeReason }}</p></template
        >
        <form v-if="data.state === 'PENDING' && !saved" @submit.prevent="withdraw">
          <h3>撤回申请</h3>
          <p>撤回后保留历史。截止、拉黑或招募下架不阻止本人撤回。</p>
          <p v-if="blocked" role="status">
            请重新读取申请；会话失效时<RouterLink to="/login">重新登录</RouterLink>。
          </p>
          <fieldset :disabled="busy || blocked" class="application-fields">
            <label for="withdraw-reason">撤回原因</label
            ><textarea
              id="withdraw-reason"
              v-model="reason"
              required
              maxlength="800"
              rows="4"
            /><label
              ><input v-model="confirmed" type="checkbox" required />确认撤回这份申请意向</label
            ><ElButton
              native-type="submit"
              :loading="busy"
              :disabled="!confirmed || !reason.trim() || blocked"
              >确认撤回申请</ElButton
            >
          </fieldset>
        </form>
      </section></ReadState
    >
  </div>
</template>
<style scoped>
.application-text {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  max-width: 72ch;
}
.application-fields {
  border: 0;
  padding: 0;
  display: grid;
  gap: 16px;
}
textarea {
  width: 100%;
  box-sizing: border-box;
  border: 1px solid var(--line);
  border-radius: 8px;
  padding: 12px;
  font: inherit;
}
</style>
