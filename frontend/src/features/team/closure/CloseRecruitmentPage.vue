<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { teamApi } from '../api'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import ReadState from '../../competition/moderation/ReadState.vue'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { actionKeys } from '../../competition/moderation/actionKeys'
import '../team.css'

const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const { session, data, loading, error, status, capture, current, reload, retry } = usePageRead(
  () => teamApi.detail(id.value),
  { private: true, key: () => id.value },
)
const reason = ref(''),
  confirmed = ref(false),
  busy = ref(false),
  blocked = ref(false),
  saved = ref(false),
  feedback = ref(''),
  keys = actionKeys()
const disabled = computed(
  () =>
    busy.value || blocked.value || saved.value || loading.value || !!error.value || !session.user,
)
const canClose = computed(
  () =>
    data.value?.lifecycle === 'ACTIVE' &&
    data.value.recruitmentStatus === 'OPEN' &&
    Number.isInteger(data.value.memberCount) &&
    data.value.memberCount > 0,
)
const feedbackType = computed(() =>
  saved.value
    ? error.value || data.value?.recruitmentStatus !== 'CLOSED'
      ? 'warning'
      : 'success'
    : 'error',
)
const successMessage = '关闭招募已保存，团队与现有成员仍保留。'
watch([id, () => session.user?.id, () => session.authGeneration], () => {
  reason.value = ''
  confirmed.value = busy.value = blocked.value = saved.value = false
  feedback.value = ''
  keys.clear()
})
watch(
  [
    reason,
    () => data.value?.version,
    () => data.value?.memberCount,
    () => data.value?.recruitmentStatus,
    () => data.value?.lifecycle,
  ],
  () => {
    confirmed.value = false
  },
)
async function refresh() {
  if (busy.value) return
  const snapshot = capture()
  confirmed.value = false
  await reload()
  if (current(snapshot) && !error.value) {
    blocked.value = false
    if (saved.value && data.value?.recruitmentStatus === 'CLOSED') feedback.value = successMessage
    else if (!saved.value) feedback.value = ''
  }
}
async function closeRecruitment() {
  if (
    !data.value ||
    !canClose.value ||
    disabled.value ||
    !confirmed.value ||
    !reason.value.trim() ||
    reason.value.trim().length > 800
  )
    return
  const snapshot = capture(),
    body = { expectedVersion: data.value.version, reason: reason.value.trim() }
  busy.value = true
  feedback.value = ''
  try {
    await teamApi.closeRecruitment(
      id.value,
      body,
      keys.forRequest('team-recruitment-close', id.value, body),
    )
    if (!current(snapshot)) return
    saved.value = true
    await reload()
    if (current(snapshot))
      feedback.value =
        error.value || data.value?.recruitmentStatus !== 'CLOSED'
          ? '关闭招募已保存，但最新状态尚未核对，请重新读取，不要重复提交。'
          : successMessage
  } catch (cause) {
    if (current(snapshot)) {
      feedback.value = errorMessage(cause)
      if (cause instanceof ApiError && [401, 403, 404, 409].includes(cause.status)) {
        blocked.value = true
        confirmed.value = false
        if (cause.status !== 409) {
          error.value = feedback.value
          status.value = cause.status
          data.value = null
        }
      }
    }
  } finally {
    if (current(snapshot)) busy.value = false
  }
}
</script>
<template>
  <div class="page-container account-page moderation-page team-closure-page">
    <div class="breadcrumb">
      <RouterLink to="/account/teams">我的团队</RouterLink><span>/</span
      ><RouterLink :to="`/account/teams/${id}`">团队详情</RouterLink><span>/</span
      ><span>关闭招募</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>关闭招募</h1>
        <p>停止寻找新成员，保留团队和现有成员关系。</p>
      </div>
      <ElButton :disabled="busy || loading" @click="refresh">读取最新招募状态</ElButton>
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
        <p class="team-text">当前有效成员 {{ data.memberCount }} 人（含队长）。</p>
        <template v-if="canClose && !saved">
          <p class="team-text" id="close-recruitment-effect">
            关闭后停止公开招募、新申请、邀请及入队；现有成员与资格占用保留。待处理请求仍可撤回或拒绝，成员可按原规则退出、转让或解散。
          </p>
          <p class="team-text" id="close-recruitment-limit">
            当前版本暂不支持重新开放招募。审核通过或队长转让不会自动重开；旧待审任务须核对最新状态再处理。这不代表官方退赛。
          </p>
          <form class="team-form recruitment-close-form" @submit.prevent="closeRecruitment">
            <fieldset
              :disabled="disabled"
              aria-describedby="close-recruitment-effect close-recruitment-limit"
            >
              <legend>确认关闭招募</legend>
              <label for="recruitment-close-reason">关闭原因（最多800字符）</label
              ><textarea
                id="recruitment-close-reason"
                v-model="reason"
                rows="3"
                maxlength="800"
                required
              />
              <label class="team-confirm"
                ><input
                  v-model="confirmed"
                  type="checkbox"
                />我已了解暂不能重开，确认关闭招募并保留现有成员</label
              >
              <ElButton
                type="primary"
                native-type="submit"
                :loading="busy"
                :disabled="disabled || !confirmed || !reason.trim() || reason.trim().length > 800"
                >确认关闭招募</ElButton
              >
            </fieldset>
            <p v-if="blocked" role="status">状态已变化，请成功读取最新状态后重新确认。</p>
          </form>
        </template>
        <template v-else-if="data.recruitmentStatus === 'CLOSED'"
          ><h3>招募已关闭</h3>
          <p class="team-text">不能新增申请、邀请或入队。当前版本暂不支持重新开放招募。</p>
          <p v-if="data.lifecycle === 'ACTIVE'" class="team-text">
            团队与现有成员仍保留，可从团队详情继续管理。
          </p>
          <p v-else class="team-text">团队已结束，历史仍保留。</p></template
        >
        <p v-else class="team-text">
          当前状态不能执行关闭，请重新读取核对。已保存的操作无需重复提交。
        </p>
        <RouterLink :to="`/account/teams/${id}`" class="text-link">返回团队详情</RouterLink>
      </section>
    </ReadState>
  </div>
</template>
