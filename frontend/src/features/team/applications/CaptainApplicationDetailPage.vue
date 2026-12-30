<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { captainApplicationApi } from './captainApi'
import { applicationLabel } from './api'
import { teamApi } from '../api'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { actionKeys, formatTime } from '../../competition/moderation/actionKeys'
const route = useRoute(),
  team = computed(() => String(route.params.id ?? '')),
  id = computed(() => String(route.params.request ?? ''))
const { session, data, loading, error, status, capture, current, reload, retry } = usePageRead(
  async () => {
    const [request, currentTeam] = await Promise.all([
      captainApplicationApi.detail(team.value, id.value),
      teamApi.detail(team.value),
    ])
    return {
      ...request,
      teamLifecycle: currentTeam.lifecycle,
      scopeId: currentTeam.scopeId,
      memberCount: currentTeam.memberCount,
      capacity: currentTeam.capacity,
    }
  },
  { private: true, key: () => `${team.value}:${id.value}` },
)
const actionStatus = ref(0),
  reason = ref(''),
  confirmed = ref(false),
  approvalReason = ref(''),
  eligibility = ref(false),
  approvalConfirmed = ref(false),
  busy = ref(false),
  blocked = ref(false),
  saved = ref(false),
  feedback = ref(''),
  keys = actionKeys()
const canReject = computed(
  () =>
    data.value?.application.state === 'PENDING' &&
    !data.value.application.deadlinePassed &&
    data.value.teamLifecycle === 'ACTIVE',
)
const canApprove = computed(() => canReject.value && data.value?.recruitmentCurrent === true)
watch([team, id, () => session.user?.id, () => session.authGeneration], () => {
  actionStatus.value = 0
  reason.value = ''
  confirmed.value = false
  approvalReason.value = ''
  eligibility.value = false
  approvalConfirmed.value = false
  busy.value = false
  blocked.value = false
  saved.value = false
  feedback.value = ''
  keys.clear()
})
watch(
  () => data.value?.application.version,
  () => {
    confirmed.value = false
    eligibility.value = false
    approvalConfirmed.value = false
  },
)
async function refresh() {
  if (busy.value) return
  const snapshot = capture()
  await reload()
  if (current(snapshot)) {
    confirmed.value = false
    eligibility.value = false
    approvalConfirmed.value = false
    if (!error.value) {
      blocked.value = false
      actionStatus.value = 0
    }
  }
}
async function reject() {
  return decide(false)
}
async function approve() {
  return decide(true)
}
watch(approvalReason, () => {
  approvalConfirmed.value = false
})
async function decide(approving: boolean) {
  if (
    !data.value ||
    !(approving ? canApprove.value : canReject.value) ||
    loading.value ||
    error.value ||
    busy.value ||
    blocked.value ||
    saved.value ||
    (approving
      ? !eligibility.value || !approvalConfirmed.value || !approvalReason.value.trim()
      : !confirmed.value || !reason.value.trim())
  )
    return
  const snapshot = capture(),
    body = {
      expectedVersion: data.value.application.version,
      reason: (approving ? approvalReason.value : reason.value).trim(),
    }
  busy.value = true
  feedback.value = ''
  try {
    const requestBody = approving ? { ...body, eligibilityAcknowledged: true } : body
    const key = keys.forRequest(
      approving ? 'approve-application' : 'reject-application',
      `${team.value}:${id.value}`,
      requestBody,
    )
    if (approving)
      await captainApplicationApi.approve(
        team.value,
        id.value,
        { ...body, eligibilityAcknowledged: true },
        key,
      )
    else await captainApplicationApi.reject(team.value, id.value, body, key)
    if (!current(snapshot)) return
    saved.value = true
    await reload()
    if (current(snapshot))
      feedback.value = error.value
        ? `${approving ? '批准' : '拒绝'}已保存，但最新记录未读取，请重试读取，不要重复提交。`
        : approving
          ? '站内入队已完成，成员关系和通知已保存；不代表官方报名成功。'
          : '申请已拒绝，原因和历史已保存，申请人将收到站内通知。'
  } catch (cause) {
    if (current(snapshot)) {
      feedback.value = errorMessage(cause)
      blocked.value = cause instanceof ApiError && [401, 403, 404, 409].includes(cause.status)
      if (cause instanceof ApiError && [401, 403, 404].includes(cause.status))
        actionStatus.value = cause.status
    }
  } finally {
    if (current(snapshot)) busy.value = false
  }
}
</script>
<template>
  <div class="page-container account-page moderation-page">
    <div class="breadcrumb">
      <RouterLink :to="`/account/teams/${team}/applications`">本队入队申请</RouterLink><span>/</span
      ><span>本队申请详情</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>本队申请详情</h1>
        <p>核对岗位与资格后批准入队，或填写原因拒绝；所有结果由服务器确认。</p>
      </div>
      <ElButton :disabled="loading || busy" @click="refresh">重新读取本队申请</ElButton>
    </div>
    <FeedbackAlert :message="feedback" :type="saved ? (error ? 'warning' : 'success') : 'error'" />
    <ReadState
      :loading="loading || session.loading"
      :error="actionStatus ? feedback : error || session.error"
      :status="actionStatus || status"
      :login="!session.user && !session.error"
      @retry="retry"
      ><section v-if="data" class="form-card captain-application-content">
        <h2>申请 #{{ data.application.id }} · {{ applicationLabel(data.application.state) }}</h2>
        <p>{{ data.application.positionTitle }} · 岗位代码 {{ data.application.positionCode }}</p>
        <p>
          已审内容版本 {{ data.application.recruitmentVersion }} · 请求版本
          {{ data.application.version }}
        </p>
        <p>
          提交 {{ formatTime(data.application.createdAt) }} · 意向截止
          {{ formatTime(data.application.expiresAt) }}
        </p>
        <p v-if="data.application.deadlinePassed && data.application.state === 'PENDING'">
          截止已过，尚未自动结案；此记录不表示可以接受入队。
        </p>
        <h3>申请理由</h3>
        <p class="captain-application-text">{{ data.message }}</p>
        <p
          v-if="data.application.state === 'PENDING' && data.recruitmentCurrent === false"
          role="status"
        >
          原申请对应的招募当前不可用于入队。可能已暂停、关闭、到期或改版；不会自动沿用新版，历史保留。仍符合条件的拒绝处理不受此提示限制。
        </p>
        <p
          v-else-if="data.application.state === 'PENDING' && data.recruitmentCurrent !== true"
          role="status"
        >
          尚未确认原申请版本是否仍可用，请重新读取后核对；确认前不提供批准入队。
        </p>
        <template
          v-if="
            ['WITHDRAWN', 'REJECTED', 'ACCEPTED', 'INVALIDATED'].includes(data.application.state)
          "
          ><h3>
            {{
              data.application.state === 'ACCEPTED'
                ? '站内入队记录'
                : data.application.state === 'INVALIDATED'
                  ? '失效记录'
                  : data.application.state === 'REJECTED'
                    ? '拒绝记录'
                    : '撤回记录'
            }}
          </h3>
          <p>{{ formatTime(data.application.closedAt) }}</p>
          <p class="captain-application-text">{{ data.closeReason }}</p></template
        >
        <form v-if="canReject && !saved" class="rejection-form" @submit.prevent="reject">
          <h3>拒绝这份申请</h3>
          <p>原因会向申请人展示。拒绝不移除现有成员，也不代表官方资格裁定。</p>
          <p v-if="blocked" role="status">
            请先重新读取本队申请；会话失效时<RouterLink to="/login">重新登录</RouterLink>。
          </p>
          <fieldset :disabled="busy || blocked">
            <label for="application-reject-reason">拒绝原因（最多800字符）</label
            ><textarea
              id="application-reject-reason"
              v-model="reason"
              required
              maxlength="800"
              rows="4"
            /><label
              ><input
                v-model="confirmed"
                type="checkbox"
                required
              />确认拒绝这份申请，并向申请人提供上述原因</label
            ><ElButton
              type="danger"
              native-type="submit"
              :loading="busy"
              :disabled="!reason.trim() || !confirmed || blocked"
              >确认拒绝申请</ElButton
            >
          </fieldset>
        </form>
        <p v-else-if="data.application.state === 'PENDING' && !saved">
          当前团队或截止状态不支持拒绝；请重新读取，历史仍保留。
        </p>
        <form v-if="canApprove && !saved" class="approval-form" @submit.prevent="approve">
          <h3>批准申请并入队</h3>
          <p>
            当前 {{ data.memberCount }}/{{ data.capacity }}
            人（含队长）。批准时重新检查来源、截止、席位、岗位、技能声明及双方限制，当前人数不保证仍有席位。
          </p>
          <p>
            <RouterLink :to="`/competitions/${data.scopeId}`">查看关联赛事与资格原文</RouterLink> ·
            <RouterLink :to="`/account/teams/${team}/members`">查看队内成员</RouterLink>
          </p>
          <p>
            自评技能不等于能力认证，平台核对不代替主办方资格确认。即使原申请版本仍可用，也必须在批准时重新检查全部入队条件。
          </p>
          <fieldset :disabled="busy || blocked">
            <label for="application-approve-reason">批准说明（最多800字符，向申请人展示）</label>
            <textarea
              id="application-approve-reason"
              v-model="approvalReason"
              required
              maxlength="800"
              rows="3"
            />
            <label
              ><input
                v-model="eligibility"
                type="checkbox"
                required
              />我已核对官方资格原文和当前岗位要求</label
            >
            <label
              ><input
                v-model="approvalConfirmed"
                type="checkbox"
                required
              />确认批准此申请并建立站内成员关系</label
            >
            <ElButton
              type="primary"
              native-type="submit"
              :loading="busy"
              :disabled="
                busy || blocked || !approvalReason.trim() || !eligibility || !approvalConfirmed
              "
              >确认批准并入队</ElButton
            >
          </fieldset>
          <p v-if="blocked" role="status">状态已变化，请成功读取最新申请后重新核对并确认。</p>
        </form>
        <p>
          站内入队不等于官方报名成功；体育、电竞等专用资格条件仍需核对原文，不能以通用技能声明替代。
        </p>
      </section></ReadState
    >
  </div>
</template>
<style scoped>
.captain-application-text {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  max-width: 72ch;
}
.rejection-form,
.approval-form {
  margin-top: 28px;
}
.rejection-form fieldset,
.approval-form fieldset {
  border: 0;
  padding: 0;
  display: grid;
  gap: 16px;
}
.rejection-form textarea,
.approval-form textarea {
  width: 100%;
  box-sizing: border-box;
  padding: 12px;
  border: 1px solid var(--line);
  border-radius: 8px;
  font: inherit;
}
.rejection-form :deep(.el-button--danger) {
  --el-button-bg-color: #b42318;
  --el-button-border-color: #b42318;
  --el-button-hover-bg-color: #912018;
  --el-button-hover-border-color: #912018;
  --el-button-active-bg-color: #7a1c15;
  --el-button-active-border-color: #7a1c15;
}
</style>
