<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { membershipApi, membershipLabel, exitReasons, type ExitReason, type LeaveBody } from './api'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { actionKeys, formatTime } from '../../competition/moderation/actionKeys'
import '../team.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const { session, data, loading, error, status, capture, current, reload, retry } = usePageRead(
  () => membershipApi.detail(id.value),
  { private: true, key: () => id.value },
)
const reason = ref<ExitReason | ''>(''),
  confirmed = ref(false),
  busy = ref(false),
  blocked = ref(false),
  saved = ref(false),
  feedback = ref(''),
  actionStatus = ref(0),
  keys = actionKeys()
const canLeave = computed(
  () =>
    data.value?.state === 'ACTIVE' &&
    data.value.lifecycle === 'ACTIVE' &&
    !data.value.currentCaptain,
)
const endReasonText = computed(() =>
  data.value?.state === 'EXITED'
    ? data.value.endReason?.replace(/^(SCHEDULE_CHANGED|GOAL_CHANGED|OTHER): /, '')
    : data.value?.endReason,
)
watch([id, () => session.user?.id, () => session.authGeneration], () => {
  reason.value = ''
  confirmed.value = false
  busy.value = false
  blocked.value = false
  saved.value = false
  feedback.value = ''
  actionStatus.value = 0
  keys.clear()
})
watch([reason, () => data.value?.teamVersion], () => {
  confirmed.value = false
})
async function refresh() {
  if (busy.value) return
  const snapshot = capture()
  await reload()
  if (current(snapshot)) {
    confirmed.value = false
    if (!error.value) {
      blocked.value = false
      actionStatus.value = 0
    }
  }
}
async function leave() {
  if (
    !data.value ||
    !canLeave.value ||
    !reason.value ||
    !confirmed.value ||
    busy.value ||
    saved.value ||
    blocked.value ||
    loading.value ||
    error.value
  )
    return
  const snapshot = capture(),
    body: LeaveBody = { expectedTeamVersion: data.value.teamVersion, reasonCode: reason.value }
  busy.value = true
  feedback.value = ''
  try {
    await membershipApi.leave(id.value, body, keys.forRequest('member-leave', id.value, body))
    if (!current(snapshot)) return
    saved.value = true
    await reload()
    if (current(snapshot))
      feedback.value = error.value
        ? '退出已保存，但最新记录未读取，请重试读取，不要重复退出。'
        : '已退出站内团队，席位已释放，成员历史保留。'
  } catch (cause) {
    if (current(snapshot)) {
      feedback.value = errorMessage(cause)
      if (cause instanceof ApiError && [401, 403, 404, 409].includes(cause.status)) {
        blocked.value = true
        confirmed.value = false
        if (cause.status !== 409) actionStatus.value = cause.status
      }
    }
  } finally {
    if (current(snapshot)) busy.value = false
  }
}
</script>
<template>
  <div class="page-container account-page moderation-page">
    <div class="breadcrumb">
      <RouterLink to="/account/team-memberships">我的成员关系</RouterLink><span>/</span
      ><span>成员记录</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>成员关系 #{{ id }}</h1>
        <p>此处记录站内合作，不改变官方报名状态。</p>
      </div>
      <ElButton :disabled="busy || loading" @click="refresh">读取最新成员记录</ElButton>
    </div>
    <FeedbackAlert :message="feedback" :type="saved ? (error ? 'warning' : 'success') : 'error'" />
    <ReadState
      :loading="loading || session.loading"
      :error="actionStatus ? feedback : error || session.error"
      :status="actionStatus || status"
      :login="!session.user && !session.error"
      @retry="session.user ? refresh() : retry()"
    >
      <section v-if="data" class="form-card membership-content">
        <h2>团队 #{{ data.teamId }} · {{ membershipLabel(data.state) }}</h2>
        <p>
          <RouterLink :to="`/account/teams/${data.teamId}/cooperation-partners`" class="text-link"
            >查看当前及历史合作对象</RouterLink
          >
        </p>
        <p>
          入队时{{ data.roleSnapshot === 'CAPTAIN' ? '担任队长' : '担任成员' }} · 加入于
          {{ formatTime(data.joinedAt) }}
        </p>
        <p v-if="data.lifecycle === 'DISSOLVED'">团队已解散，历史保留。</p>
        <p v-if="data.lifecycle === 'COMPLETED'">
          队长已标记站内合作完成，历史保留。此标记不是官方参赛或获奖证明，不自动取得评价资格。
        </p>
        <p v-if="data.state === 'ACTIVE' && data.lifecycle === 'ACTIVE'">
          <RouterLink :to="`/account/teams/${data.teamId}/members`" class="text-link"
            >查看队内成员</RouterLink
          >
        </p>
        <p>
          <RouterLink :to="`/competitions/${data.scopeId}`" class="text-link"
            >查看关联赛事（可能正在复核或已归档）</RouterLink
          >
        </p>
        <template v-if="data.state !== 'ACTIVE'"
          ><h3>成员结束记录</h3>
          <p>{{ formatTime(data.leftAt) }}</p>
          <p class="team-text">{{ endReasonText }}</p>
          <p>原申请和成员历史不会删除；再次组队须重新申请并通过实时校验。</p></template
        >
        <template v-else-if="data.currentCaptain"
          ><h3>队长成员记录</h3>
          <p>队长不能直接退出。须先完成经受让成员确认的转让，或明确解散团队。</p>
          <RouterLink :to="`/account/teams/${data.teamId}`" class="text-link"
            >前往队长管理页</RouterLink
          ></template
        >
        <form v-else-if="canLeave && !saved" class="team-form" @submit.prevent="leave">
          <fieldset :disabled="busy || blocked">
            <legend>退出站内团队</legend>
            <p>
              退出后释放本届次赛道的席位，队长会收到通知。历史保留，退出后不能继续查看队内名单；这不会替你取消官方报名。
            </p>
            <label for="member-exit-reason">退出原因</label
            ><select id="member-exit-reason" v-model="reason" required>
              <option value="" disabled>请选择退出原因</option>
              <option v-for="option in exitReasons" :key="option.code" :value="option.code">
                {{ option.label }}
              </option>
            </select>
            <label class="team-confirm"
              ><input v-model="confirmed" type="checkbox" />确认退出此段成员关系并释放席位</label
            >
            <ElButton
              type="danger"
              native-type="submit"
              :loading="busy"
              :disabled="!reason || !confirmed || busy || blocked"
              >确认退出团队</ElButton
            >
          </fieldset>
          <p v-if="blocked" role="status">成员关系或权限已变化，请读取最新记录后重新确认。</p>
        </form>
      </section>
    </ReadState>
  </div>
</template>
