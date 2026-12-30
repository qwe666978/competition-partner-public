<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { teamApi } from '../api'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import ReadState from '../../competition/moderation/ReadState.vue'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { actionKeys, formatTime } from '../../competition/moderation/actionKeys'
import '../team.css'

const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const { session, data, loading, error, status, capture, current, reload, retry } = usePageRead(
  () => teamApi.detail(id.value),
  { private: true, key: () => id.value },
)
const reason = ref(''),
  confirmed = ref(false),
  consequences = ref(false),
  busy = ref(false),
  blocked = ref(false),
  saved = ref(false),
  feedback = ref(''),
  keys = actionKeys()
const disabled = computed(
  () =>
    busy.value || blocked.value || saved.value || loading.value || !!error.value || !session.user,
)
const canComplete = computed(
  () =>
    data.value?.lifecycle === 'ACTIVE' &&
    ['OPEN', 'CLOSED'].includes(data.value.recruitmentStatus) &&
    Number.isInteger(data.value.version) &&
    data.value.version > 0 &&
    Number.isInteger(data.value.memberCount) &&
    data.value.memberCount > 0 &&
    data.value.memberCount <= data.value.capacity,
)
const feedbackType = computed(() =>
  saved.value
    ? error.value || data.value?.lifecycle !== 'COMPLETED'
      ? 'warning'
      : 'success'
    : 'error',
)
const successMessage = '站内合作完成标记已保存，有效成员关系已结束，历史保留。'
watch([id, () => session.user?.id, () => session.authGeneration], () => {
  reason.value = ''
  confirmed.value = consequences.value = busy.value = blocked.value = saved.value = false
  feedback.value = ''
  keys.clear()
})
watch(
  [
    reason,
    () => data.value?.version,
    () => data.value?.memberCount,
    () => data.value?.lifecycle,
    () => data.value?.recruitmentStatus,
  ],
  () => {
    confirmed.value = consequences.value = false
  },
)
async function refresh() {
  if (busy.value) return
  const snapshot = capture()
  confirmed.value = consequences.value = false
  await reload()
  if (current(snapshot) && !error.value) {
    blocked.value = false
    if (saved.value && data.value?.lifecycle === 'COMPLETED') feedback.value = successMessage
    else if (!saved.value) feedback.value = ''
  }
}
async function complete() {
  if (
    !data.value ||
    !canComplete.value ||
    disabled.value ||
    !confirmed.value ||
    !consequences.value ||
    !reason.value.trim() ||
    reason.value.trim().length > 800
  )
    return
  const snapshot = capture(),
    body = {
      expectedVersion: data.value.version,
      reason: reason.value.trim(),
      confirmed: true as const,
    }
  busy.value = true
  feedback.value = ''
  try {
    await teamApi.complete(id.value, body, keys.forRequest('team-complete', id.value, body))
    if (!current(snapshot)) return
    saved.value = true
    await reload()
    if (current(snapshot))
      feedback.value =
        error.value || data.value?.lifecycle !== 'COMPLETED'
          ? '完成标记已保存，但最新状态尚未核对，请重新读取，不要重复提交。'
          : successMessage
  } catch (cause) {
    if (current(snapshot)) {
      feedback.value = errorMessage(cause)
      if (cause instanceof ApiError && [401, 403, 404, 409].includes(cause.status)) {
        blocked.value = true
        confirmed.value = consequences.value = false
        if (cause.status !== 409) {
          error.value = feedback.value
          status.value = cause.status
          data.value = null
          reason.value = ''
          keys.clear()
        }
      }
    }
  } finally {
    if (current(snapshot)) busy.value = false
  }
}
</script>

<template>
  <div class="page-container account-page moderation-page team-completion-page">
    <div class="breadcrumb">
      <RouterLink to="/account/teams">我的团队</RouterLink><span>/</span>
      <RouterLink :to="`/account/teams/${id}`">团队详情</RouterLink><span>/</span>
      <span>标记站内合作完成</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>标记站内合作完成</h1>
        <p>记录本站合作结束，保留团队和成员历史。</p>
      </div>
      <ElButton :disabled="busy || loading" @click="refresh">读取最新团队状态</ElButton>
    </div>
    <FeedbackAlert :message="feedback" :type="feedbackType" />
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.user ? refresh() : retry()"
    >
      <section v-if="data" class="form-card team-content">
        <h2>{{ data.name }}</h2>
        <template v-if="canComplete && !saved">
          <p class="team-text">将结束当前 {{ data.memberCount }} 人的有效成员关系（含队长）。</p>
          <p class="team-text" id="complete-team-effect">
            本届次赛道的有效资格将释放，公开招募停止，待处理申请、邀请和队长转让失效，待审招募取消；相关用户收到站内通知，成员与提交历史保留。
          </p>
          <p class="team-text" id="complete-team-limit">
            标记不可撤销，不能改成解散。它只记录队长的站内决定，不代表官方报名、参赛或获奖证明，也不自动取得评价资格。
          </p>
          <form class="team-form team-completion-form" @submit.prevent="complete">
            <fieldset
              :disabled="disabled"
              aria-describedby="complete-team-effect complete-team-limit complete-team-privacy"
            >
              <legend>确认结束站内合作</legend>
              <label for="team-complete-reason">结束说明（最多800字符）</label>
              <textarea
                id="team-complete-reason"
                v-model="reason"
                rows="3"
                maxlength="800"
                required
                aria-describedby="complete-team-privacy"
              />
              <p id="complete-team-privacy" class="team-text">
                说明将保留在相关成员的本人结束历史中，不公开展示；请勿填写联系方式或其他敏感信息。
              </p>
              <label class="team-confirm"
                ><input
                  v-model="confirmed"
                  type="checkbox"
                />确认结束上述全部成员关系并释放资格</label
              >
              <label class="team-confirm"
                ><input
                  v-model="consequences"
                  type="checkbox"
                />我了解标记不可撤销、说明的可见范围及官方证明限制</label
              >
              <ElButton
                type="primary"
                native-type="submit"
                :loading="busy"
                :disabled="
                  disabled ||
                  !confirmed ||
                  !consequences ||
                  !reason.trim() ||
                  reason.trim().length > 800
                "
                >确认结束站内合作</ElButton
              >
            </fieldset>
            <p v-if="blocked" role="status">状态已变化，请成功读取最新团队后重新确认。</p>
          </form>
        </template>
        <div v-else-if="data.lifecycle === 'COMPLETED'">
          <h3>队长已标记站内合作完成</h3>
          <p class="team-text">{{ data.endReason }}</p>
          <p>{{ formatTime(data.endedAt) }}</p>
          <p>有效资格已释放，历史保留。这不是官方参赛或获奖证明，不自动取得评价资格。</p>
        </div>
        <div v-else-if="data.lifecycle === 'DISSOLVED'">
          <h3>团队已解散</h3>
          <p>解散记录保留，不能再标记合作完成。</p>
        </div>
        <p v-else class="team-text">
          当前状态不能执行完成标记，请重新读取核对。已保存的操作无需重复提交。
        </p>
        <RouterLink :to="`/account/teams/${id}`" class="text-link">返回团队详情</RouterLink>
      </section>
    </ReadState>
  </div>
</template>
