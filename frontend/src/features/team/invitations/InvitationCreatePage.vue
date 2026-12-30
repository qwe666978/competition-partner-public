<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { invitationApi, type Receipt } from './api'
import { teamApi } from '../api'
import { loadOffer } from './offer'
import { useInvitationPage } from './useInvitationPage'
import { useInvitationSelection } from './invitation-selection'
import InvitationOffer from './InvitationOffer.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import ReadState from '../../competition/moderation/ReadState.vue'
import '../team.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const selection = useInvitationSelection()
let suggested = selection.take(id.value)
const selectionNote = ref('')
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
  current,
  capture,
} = useInvitationPage(
  async () => {
    const [team, context] = await Promise.all([teamApi.detail(id.value), loadOffer(id.value)])
    return { team, ...context }
  },
  () => id.value,
)
const target = ref(''),
  position = ref(''),
  message = ref(''),
  ack = ref(false),
  confirmed = ref(false),
  receipt = ref<Receipt | null>(null)
watch([data, id, () => session.user?.id, () => session.authGeneration], () => {
  target.value = position.value = message.value = ''
  ack.value = confirmed.value = false
  receipt.value = null
  selectionNote.value = ''
  if (!suggested || !data.value) return
  const current = data.value.offer
  if (
    current.team.id === suggested.teamId &&
    current.team.recruitmentVersion === suggested.version &&
    current.positions.some((p) => p.code === suggested?.position)
  ) {
    target.value = suggested.target
    position.value = suggested.position
    selectionNote.value = '已带入你在推荐页选中的对象与岗位。请核对编号、岗位，填写说明并确认。'
  } else {
    selectionNote.value = '招募版本或岗位已变化，未带入推荐对象。请返回推荐页重新核对。'
  }
  suggested = undefined
})
watch(
  [id, () => session.user?.id, () => session.authGeneration, error],
  () => {
    suggested = undefined
  },
  { flush: 'sync' },
)
watch([target, position, message, blocked], () => {
  ack.value = confirmed.value = false
})
const validTarget = computed(
  () =>
    /^[1-9][0-9]{0,18}$/.test(target.value) &&
    BigInt(target.value) <= 9223372036854775807n &&
    target.value !== session.user?.id,
)
async function create() {
  if (
    !data.value ||
    disabled.value ||
    !confirmed.value ||
    !ack.value ||
    !/^[1-9][0-9]{0,18}$/.test(target.value) ||
    BigInt(target.value) > 9223372036854775807n ||
    target.value === session.user?.id ||
    !data.value.offer.positions.some((p) => p.code === position.value) ||
    !message.value.trim() ||
    message.value.trim().length > 800
  )
    return
  const body = {
      targetUserId: target.value,
      expectedRecruitmentVersion: data.value.offer.team.recruitmentVersion,
      positionCode: position.value,
      message: message.value.trim(),
      eligibilityAcknowledged: true,
    },
    snapshot = capture()
  let result: Receipt | undefined
  await write('invitation-create', id.value, body, async (key) => {
    result = await invitationApi.create(id.value, body, key)
  })
  if (current(snapshot) && saved.value && result) receipt.value = result
}
</script>
<template>
  <div class="page-container account-page moderation-page invitation-page">
    <div class="breadcrumb">
      <RouterLink :to="`/account/teams/${id}`">团队详情</RouterLink><span>/</span
      ><span>发出组队邀请</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>发出组队邀请</h1>
        <p>仅当前队长可操作。对方须主动开启接收，接受时仍需重新检查资格和席位。</p>
      </div>
      <ElButton :disabled="busy || loading" @click="refresh">重新读取招募</ElButton>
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
        <template v-if="saved"
          ><h2>邀请已记录</h2>
          <RouterLink v-if="receipt" :to="`/account/team-invitations/${receipt.id}`"
            >查看本次邀请</RouterLink
          ><RouterLink v-else to="/account/team-invitations">查看邀请记录</RouterLink></template
        ><template v-else
          ><InvitationOffer :offer="data.offer" :source="data.source" />
          <form class="team-form" @submit.prevent="create">
            <fieldset :disabled="disabled">
              <legend>邀请一位已知用户</legend>
              <p v-if="selectionNote" role="status">{{ selectionNote }}</p>
              <label for="invite-target">受邀用户编号</label
              ><input
                id="invite-target"
                v-model="target"
                inputmode="numeric"
                maxlength="19"
                pattern="[1-9][0-9]{0,18}"
                required
              />
              <p>可使用对方提供的编号或从岗位推荐中选择。不支持按邮箱或手机号搜索。</p>
              <p v-if="target && !validTarget" role="alert">请输入有效的其他用户编号。</p>
              <label for="invite-position">邀请岗位</label
              ><select id="invite-position" v-model="position" required>
                <option value="" disabled>请选择岗位</option>
                <option v-for="p in data.offer.positions" :key="p.code" :value="p.code">
                  {{ p.title }}（{{ p.code }}）
                </option></select
              ><label for="invite-message">邀请说明（最多800字符）</label
              ><textarea
                id="invite-message"
                v-model="message"
                maxlength="800"
                rows="3"
                required
              /><label
                ><input v-model="ack" type="checkbox" />我已核对当前赛事资格原文与岗位要求</label
              ><label
                ><input
                  v-model="confirmed"
                  type="checkbox"
                />确认向所填用户发出邀请，不立即入队</label
              ><ElButton
                type="primary"
                native-type="submit"
                :disabled="
                  disabled || !ack || !confirmed || !validTarget || !position || !message.trim()
                "
                >发送组队邀请</ElButton
              >
            </fieldset>
            <p v-if="blocked">状态或权限已变化，请重新读取招募并再次选择确认。</p>
          </form></template
        >
      </section></ReadState
    >
  </div>
</template>
