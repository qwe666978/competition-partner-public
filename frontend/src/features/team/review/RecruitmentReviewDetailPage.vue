<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { isSportSnapshot } from '../sport/model'
import { isGameSnapshot } from '../game/model'
import { isVenueSnapshot } from '../sport-venues/model'
import { isPositionSportSnapshot } from '../position-sport/model'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { recruitmentReviewApi, type RecruitmentApprovalInput } from './api'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { actionKeys, formatTime } from '../../competition/moderation/actionKeys'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import RecruitmentSnapshot from '../submissions/RecruitmentSnapshot.vue'
import ReadinessPanel from './ReadinessPanel.vue'
import ApprovalForm from './ApprovalForm.vue'
import { isMatchingTags } from '../matching-tags/tags'
import { isSchedule } from '../schedule/model'
import { hasPositionCooperation } from '../position-cooperation/model'
import { hasPositionExperience } from '../position-experience/model'
import { hasPositionTime } from '../position-time/model'
import { hasPositionLocation } from '../position-location/model'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const { session, data, loading, error, status, reviewer, capture, current, reload, retry } =
  usePageRead(() => recruitmentReviewApi.detail(id.value), {
    private: true,
    reviewer: true,
    key: () => id.value,
  })
const reason = ref(''),
  confirmed = ref(false),
  busy = ref(false),
  saved = ref<'approve' | 'reject' | null>(null),
  activeDecision = ref<'approve' | 'reject' | null>(null),
  conflict = ref(false),
  denied = ref(0),
  feedback = ref(''),
  keys = actionKeys()
const emptyChecks = () => ({
  sourceChecked: false,
  eligibilityChecked: false,
  positionsChecked: false,
  contentSafetyChecked: false,
})
const approval = ref<RecruitmentApprovalInput>({ reason: '', checks: emptyChecks() })
watch([() => session.user?.id, () => session.authGeneration, id, reviewer], () => {
  reason.value = ''
  confirmed.value = false
  busy.value = false
  saved.value = null
  activeDecision.value = null
  approval.value = { reason: '', checks: emptyChecks() }
  conflict.value = false
  denied.value = 0
  feedback.value = ''
  keys.clear()
})
watch(data, () => {
  confirmed.value = false
  approval.value.checks = emptyChecks()
})
const writable = computed(
  () =>
    !!data.value &&
    isSportSnapshot(data.value.snapshot.sportRequirement) &&
    isGameSnapshot(data.value.snapshot.gameRequirement) &&
    isVenueSnapshot(data.value.snapshot.sportVenueRequirement) &&
    isMatchingTags(data.value.snapshot.matching) &&
    isSchedule(data.value.snapshot.schedule) &&
    hasPositionTime(data.value.snapshot.positions) &&
    hasPositionExperience(data.value.snapshot.positions) &&
    hasPositionCooperation(data.value.snapshot.positions) &&
    hasPositionLocation(data.value.snapshot.positions) &&
    data.value.snapshot.positions.every((p) =>
      isPositionSportSnapshot(p.sportPositionRequirement),
    ) &&
    reviewer.value &&
    data.value.snapshot.state === 'PENDING' &&
    Number.isSafeInteger(data.value.reviewVersion) &&
    data.value.reviewVersion > 0,
)
async function readCurrent() {
  if (busy.value || saved.value) return
  const snapshot = capture()
  await reload()
  if (current(snapshot) && !error.value) {
    conflict.value = false
    denied.value = 0
    feedback.value = ''
    confirmed.value = false
  }
}
function readinessUnavailable(status: number, message: string) {
  denied.value = status
  feedback.value = message
  confirmed.value = false
  approval.value.checks = emptyChecks()
}
async function decide(kind: 'approve' | 'reject', input?: RecruitmentApprovalInput) {
  if (
    !data.value ||
    !writable.value ||
    busy.value ||
    saved.value ||
    conflict.value ||
    denied.value ||
    loading.value
  )
    return
  if (
    kind === 'reject' &&
    (!confirmed.value || !reason.value.trim() || reason.value.trim().length > 800)
  )
    return
  if (
    kind === 'approve' &&
    (!input ||
      !input.reason.trim() ||
      input.reason.trim().length > 800 ||
      !input.checks.sourceChecked ||
      !input.checks.eligibilityChecked ||
      !input.checks.positionsChecked ||
      !input.checks.contentSafetyChecked)
  )
    return
  const snapshot = capture(),
    body = {
      expectedVersion: data.value.reviewVersion,
      reason: kind === 'approve' ? input!.reason.trim() : reason.value.trim(),
    }
  busy.value = true
  activeDecision.value = kind
  feedback.value = ''
  try {
    if (kind === 'approve') {
      const request = { ...body, checks: { ...input!.checks } }
      await recruitmentReviewApi.approve(
        id.value,
        request,
        keys.forRequest('recruitment-approve', id.value, request),
      )
    } else {
      await recruitmentReviewApi.reject(
        id.value,
        body,
        keys.forRequest('recruitment-reject', id.value, body),
      )
    }
    if (!current(snapshot) || denied.value) return
    saved.value = kind
    confirmed.value = false
    approval.value.checks = emptyChecks()
    feedback.value =
      kind === 'approve' ? '审核通过已保存，公开展示受实时条件限制。' : '驳回已保存，招募仍未公开。'
  } catch (cause) {
    if (current(snapshot)) {
      feedback.value = errorMessage(cause)
      if (cause instanceof ApiError) {
        conflict.value = cause.status === 409
        if (conflict.value) {
          confirmed.value = false
          approval.value.checks = emptyChecks()
        }
        if ([401, 403, 404].includes(cause.status)) denied.value = cause.status
      }
    }
  } finally {
    if (current(snapshot)) {
      busy.value = false
      activeDecision.value = null
    }
  }
}
</script>
<template>
  <div class="page-container account-page moderation-page">
    <div class="breadcrumb">
      <RouterLink to="/admin/team-recruitment-submissions">招募审核任务</RouterLink><span>/</span
      ><span>已领取快照</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>已领取的招募快照 #{{ id }}</h1>
        <p>提交时的内容可能与当前来源不同；请核对最新官方规则。领取不会使招募公开。</p>
      </div>
      <ElButton v-if="reviewer && !saved" :disabled="loading || busy" @click="readCurrent"
        >重新读取领取快照</ElButton
      >
    </div>
    <FeedbackAlert :message="feedback" :type="saved ? 'success' : 'error'" />
    <section v-if="saved" class="form-card team-content">
      <h2>{{ saved === 'approve' ? '审核通过已保存' : '驳回已保存' }}</h2>
      <p v-if="saved === 'approve'">
        已审快照与人工审查说明已保留，并已向队长发送站内通知。已审内容只有在当前赛事、团队及招募条件允许时才会公开，不代表官方报名或主办方资格确认。
      </p>
      <p v-else>
        本次提交的快照与理由已保留，并已向队长发送站内通知。队长可查看理由、修改草稿后手动重提。
      </p>
      <RouterLink to="/admin/team-recruitment-submissions" class="text-link"
        >返回招募任务队列</RouterLink
      >
    </section>
    <ReadState
      v-else
      :loading="loading || session.loading || !session.initialized"
      :login="!session.user && !session.error"
      :forbidden="!!session.user && !reviewer"
      :error="error || session.error || (denied ? feedback : '')"
      :status="denied || status"
      @retry="session.user ? readCurrent() : retry()"
    >
      <template v-if="data"
        ><div class="recruitment-assignment-info">
          <p>审核版本 {{ data.reviewVersion }} · 领取于 {{ formatTime(data.claimedAt) }}</p>
          <RouterLink :to="`/competitions/${data.snapshot.scopeId}`" class="text-link"
            >查看当前公开赛事（可能不可用）</RouterLink
          >
        </div>
        <RecruitmentSnapshot :snapshot="data.snapshot" />
        <ReadinessPanel
          :id="id"
          :review-version="data.reviewVersion"
          :submitted-version="data.snapshot.submittedVersion"
          :disabled="busy || conflict || !!denied || loading || !writable"
          @unavailable="readinessUnavailable"
        />
        <ApprovalForm
          v-if="writable"
          v-model="approval"
          :disabled="busy || conflict || !!denied || loading"
          :busy="busy && activeDecision === 'approve'"
          @submit="decide('approve', $event)"
        />
        <p v-if="conflict" role="status">状态已变化，请重新读取领取快照后再次确认。</p>
        <form
          id="recruitment-reject-form"
          v-if="writable"
          class="form-card team-content team-form recruitment-decision"
          @submit.prevent="decide('reject')"
        >
          <fieldset :disabled="busy || conflict || !!denied || loading">
            <legend>驳回本次招募</legend>
            <p>驳回会保留理由，解除草稿编辑冻结。当前团队和历史成员关系保留，招募不会公开。</p>
            <label for="recruitment-reject-reason">驳回理由（最多800字符）</label
            ><textarea
              id="recruitment-reject-reason"
              v-model="reason"
              rows="4"
              maxlength="800"
              required
            /><label class="team-confirm"
              ><input
                id="recruitment-reject-confirm"
                v-model="confirmed"
                type="checkbox"
              />确认驳回本次招募并通知队长</label
            ><ElButton
              type="danger"
              native-type="submit"
              :loading="busy && activeDecision === 'reject'"
              :disabled="busy || conflict || !!denied || !confirmed || !reason.trim()"
              >驳回招募</ElButton
            >
          </fieldset>
        </form>
      </template>
    </ReadState>
    <p v-if="status === 404 && reviewer" role="status">
      未领取、已分配给他人、任务撤回或团队解散时，此处不提供完整内容。请返回队列核对。
    </p>
  </div>
</template>
