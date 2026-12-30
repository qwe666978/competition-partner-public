<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { invitationApi, invitationLabel } from './api'
import { loadOffer } from './offer'
import { ApiError, errorMessage } from '../../../api/http'
import { useInvitationPage } from './useInvitationPage'
import InvitationOffer from './InvitationOffer.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import ReadState from '../../competition/moderation/ReadState.vue'
import { formatTime } from '../../competition/moderation/actionKeys'
import '../team.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const {
  session,
  data,
  loading,
  error,
  status,
  retry,
  refresh,
  write,
  busy,
  saved,
  blocked,
  feedback,
  actionStatus,
  disabled,
} = useInvitationPage(
  async () => {
    const item = await invitationApi.detail(id.value)
    let context: Awaited<ReturnType<typeof loadOffer>> | null = null,
      contextError = ''
    if (item.state === 'PENDING')
      try {
        context = await loadOffer(item.teamId)
      } catch (cause) {
        if (cause instanceof ApiError && [401, 403].includes(cause.status)) throw cause
        contextError = errorMessage(cause)
      }
    return { item, context, contextError }
  },
  () => id.value,
)
const recipient = computed(() => !!data.value && data.value.item.targetUserId === session.user?.id),
  manager = computed(
    () =>
      !!data.value &&
      [data.value.item.inviterId, data.value.item.currentCaptainId].includes(
        session.user?.id ?? '',
      ),
  )
const canAccept = computed(
  () =>
    recipient.value &&
    data.value?.item.state === 'PENDING' &&
    !data.value.item.deadlinePassed &&
    data.value.item.recruitmentAvailable &&
    data.value.item.originalCaptainCurrent &&
    !!data.value.context &&
    data.value.context.offer.team.recruitmentVersion === data.value.item.recruitmentVersion,
)
const decision = ref<'' | 'accept' | 'reject'>(''),
  reason = ref(''),
  ack = ref(false),
  confirmed = ref(false),
  action = computed(() => (recipient.value ? decision.value : manager.value ? 'withdraw' : ''))
watch([data, id, () => session.user?.id, () => session.authGeneration], () => {
  decision.value = ''
  reason.value = ''
  ack.value = confirmed.value = false
})
watch([decision, reason, blocked], () => {
  ack.value = confirmed.value = false
})
async function respond() {
  if (
    !data.value ||
    disabled.value ||
    !action.value ||
    data.value.item.state !== 'PENDING' ||
    !reason.value.trim() ||
    reason.value.trim().length > 800 ||
    !confirmed.value ||
    (action.value === 'accept' && (!canAccept.value || !ack.value))
  )
    return
  const body =
      action.value === 'accept'
        ? {
            expectedVersion: data.value.item.version,
            expectedRecruitmentVersion: data.value.item.recruitmentVersion,
            reason: reason.value.trim(),
            eligibilityAcknowledged: true,
            confirmed: true,
          }
        : { expectedVersion: data.value.item.version, reason: reason.value.trim() },
    kind = action.value
  await write(`invitation-${kind}`, id.value, body, (key) =>
    invitationApi.respond(id.value, kind, body, key),
  )
}
</script>
<template>
  <div class="page-container account-page moderation-page invitation-page">
    <div class="breadcrumb">
      <RouterLink to="/account/team-invitations">我的组队邀请</RouterLink><span>/</span
      ><span>邀请详情</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>组队邀请详情</h1>
        <p>受邀本人明确接受后才入队，邀请不会预留席位。</p>
      </div>
      <ElButton :disabled="busy || loading" @click="refresh">重新读取邀请</ElButton>
    </div>
    <FeedbackAlert
      :message="feedback"
      :type="saved ? (error ? 'warning' : 'success') : 'error'"
    /><ReadState
      :loading="loading || session.loading"
      :error="actionStatus ? feedback : error || session.error"
      :status="actionStatus || status"
      :login="!session.user && !session.error"
      @retry="session.user ? refresh() : retry()"
      ><section v-if="data" class="form-card membership-content">
        <h2>团队 #{{ data.item.teamId }} · {{ invitationLabel(data.item.state) }}</h2>
        <p>
          发起人 #{{ data.item.inviterId }} → 受邀者 #{{ data.item.targetUserId }} · 岗位
          {{ data.item.positionCode }}
        </p>
        <p>
          截止 {{ formatTime(data.item.expiresAt) }} · 招募版本 {{ data.item.recruitmentVersion }}
        </p>
        <h3>邀请说明</h3>
        <p class="team-text">{{ data.item.message }}</p>
        <template v-if="data.item.state === 'ACCEPTED'"
          ><h3>站内入队已完成</h3>
          <p>这是历史结果，当前成员状态请查看本人的成员关系；不代表官方报名或参赛证明。</p>
          <RouterLink to="/account/team-memberships">查看我的成员关系</RouterLink></template
        ><template v-if="data.item.state !== 'PENDING'"
          ><h3>处理记录</h3>
          <p>{{ formatTime(data.item.closedAt) }}</p>
          <p class="team-text">{{ data.item.closeReason }}</p></template
        ><template v-else
          ><InvitationOffer
            v-if="data.context && canAccept"
            :offer="data.context.offer"
            :source="data.context.source"
          />
          <p v-if="data.item.deadlinePassed">邀请已到期，不能接受；仍可拒绝或撤回。</p>
          <p v-if="!data.item.originalCaptainCurrent || !data.item.recruitmentAvailable">
            队长或招募条件已变化，不能据旧邀请入队。
          </p>
          <p v-if="data.contextError">
            当前招募暂不可读取：{{ data.contextError }}。不能据旧资料接受，请重新读取。
          </p>
          <form v-if="(recipient || manager) && !saved" class="team-form" @submit.prevent="respond">
            <fieldset :disabled="disabled">
              <legend>{{ recipient ? '回应邀请' : '撤回邀请' }}</legend>
              <template v-if="recipient"
                ><label for="invite-decision">处理方式</label
                ><select id="invite-decision" v-model="decision" required>
                  <option value="" disabled>请选择处理方式</option>
                  <option value="accept" :disabled="!canAccept">接受并入队</option>
                  <option value="reject">拒绝邀请</option>
                </select></template
              ><label for="invite-reason">处理说明（最多800字符）</label
              ><textarea
                id="invite-reason"
                v-model="reason"
                maxlength="800"
                rows="3"
                required
              /><label v-if="action === 'accept'"
                ><input v-model="ack" type="checkbox" />我已核对赛事资格与当前岗位要求</label
              ><label
                ><input v-model="confirmed" type="checkbox" />{{
                  action === 'accept'
                    ? '确认接受邀请并建立站内成员关系'
                    : recipient
                      ? '确认拒绝本次邀请'
                      : '确认撤回本次邀请'
                }}</label
              ><ElButton
                type="primary"
                native-type="submit"
                :disabled="
                  disabled ||
                  !action ||
                  !confirmed ||
                  !reason.trim() ||
                  (action === 'accept' && (!canAccept || !ack))
                "
                >{{
                  action === 'accept'
                    ? '确认接受并入队'
                    : recipient
                      ? '确认拒绝邀请'
                      : '确认撤回邀请'
                }}</ElButton
              >
            </fieldset>
            <p v-if="blocked">状态或权限已变化，请成功重读后重新确认。</p>
          </form></template
        >
      </section></ReadState
    >
  </div>
</template>
