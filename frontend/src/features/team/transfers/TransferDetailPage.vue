<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { transferApi, transferLabel } from './api'
import { membershipApi, type Roster } from '../memberships/api'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import ReadState from '../../competition/moderation/ReadState.vue'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { actionKeys, formatTime } from '../../competition/moderation/actionKeys'
import '../team.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const { session, data, loading, error, status, reload, retry, capture, current } = usePageRead(
  async () => {
    const item = await transferApi.detail(id.value)
    let roster: Roster | null = null,
      contextError = ''
    try {
      roster = await membershipApi.roster(item.teamId, 1)
    } catch (cause) {
      if (cause instanceof ApiError && [401, 403].includes(cause.status)) throw cause
      contextError = errorMessage(cause)
    }
    return { item, roster, contextError }
  },
  { private: true, key: () => id.value },
)
const decision = ref<'' | 'accept' | 'reject'>(''),
  reason = ref(''),
  confirmed = ref(false),
  busy = ref(false),
  blocked = ref(false),
  saved = ref(false),
  feedback = ref(''),
  actionStatus = ref(0),
  keys = actionKeys()
const sender = computed(() => !!data.value && data.value.item.fromUserId === session.user?.id),
  recipient = computed(() => !!data.value && data.value.item.toUserId === session.user?.id)
const canAccept = computed(
  () =>
    recipient.value &&
    data.value?.item.state === 'PENDING' &&
    !data.value.item.deadlinePassed &&
    data.value.item.contextValid &&
    !!data.value.roster &&
    Number.isSafeInteger(data.value.roster.teamVersion) &&
    data.value.roster.teamVersion > 0 &&
    !data.value.contextError,
)
const action = computed(() => (sender.value ? 'withdraw' : decision.value))
watch([id, () => session.user?.id, () => session.authGeneration], () => {
  decision.value = ''
  reason.value = ''
  confirmed.value = false
  busy.value = false
  blocked.value = false
  saved.value = false
  feedback.value = ''
  actionStatus.value = 0
  keys.clear()
})
watch(
  [decision, reason, () => data.value?.item.version, () => data.value?.roster?.teamVersion],
  () => {
    confirmed.value = false
  },
)
async function refresh() {
  if (busy.value) return
  const snapshot = capture()
  await reload()
  if (current(snapshot) && !error.value) {
    blocked.value = false
    actionStatus.value = 0
    confirmed.value = false
  }
}
async function respond() {
  const kind = action.value
  if (
    !data.value ||
    !kind ||
    data.value.item.state !== 'PENDING' ||
    (!sender.value && !recipient.value) ||
    (kind === 'accept' && !canAccept.value) ||
    !reason.value.trim() ||
    reason.value.trim().length > 800 ||
    !confirmed.value ||
    busy.value ||
    blocked.value ||
    saved.value ||
    loading.value ||
    error.value
  )
    return
  const snapshot = capture(),
    body =
      kind === 'accept'
        ? {
            expectedVersion: data.value.item.version,
            expectedTeamVersion: data.value.roster!.teamVersion,
            reason: reason.value.trim(),
            confirmed: true,
          }
        : { expectedVersion: data.value.item.version, reason: reason.value.trim() }
  busy.value = true
  feedback.value = ''
  try {
    await transferApi.respond(
      id.value,
      kind,
      body,
      keys.forRequest(`transfer-${kind}`, id.value, body),
    )
    if (!current(snapshot)) return
    saved.value = true
    await reload()
    if (current(snapshot))
      feedback.value = error.value
        ? '操作已保存，但最新记录未读取，请重试读取，不要重复提交。'
        : kind === 'accept'
          ? '已接任队长，成员和岗位保留；招募暂停，需核对重提审核。'
          : kind === 'reject'
            ? '转让已拒绝，当前队长未更换。'
            : '转让已撤回，当前队长未更换。'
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
  <div class="page-container account-page moderation-page captain-transfer-page">
    <div class="breadcrumb">
      <RouterLink to="/account/captain-transfers">队长转让记录</RouterLink><span>/</span
      ><span>转让详情</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>队长转让详情</h1>
        <p>意向须接收者明确接受才生效，站内角色不代表官方报名或资格认证。</p>
      </div>
      <ElButton :disabled="busy || loading" @click="refresh">读取最新转让</ElButton>
    </div>
    <FeedbackAlert :message="feedback" :type="saved ? (error ? 'warning' : 'success') : 'error'" />
    <ReadState
      :loading="loading || session.loading"
      :error="actionStatus ? feedback : error || session.error"
      :status="actionStatus || status"
      :login="!session.user && !session.error"
      @retry="session.user ? refresh() : retry()"
      ><section v-if="data" class="form-card membership-content">
        <h2>团队 #{{ data.item.teamId }} · {{ transferLabel(data.item.state) }}</h2>
        <p>发起人 #{{ data.item.fromUserId }} → 接收者 #{{ data.item.toUserId }}</p>
        <p>
          发起 {{ formatTime(data.item.createdAt) }} · 截止 {{ formatTime(data.item.expiresAt) }}
        </p>
        <h3>转让说明</h3>
        <p class="team-text">{{ data.item.message }}</p>
        <template v-if="data.item.state === 'ACCEPTED'"
          ><h3>转让已接受</h3>
          <p>
            当时已更换队长，成员与岗位保留。公开招募暂停、待审提交取消，须当前队长核对并重提审核；后续角色以当前队伍为准。
          </p>
          <p>
            <RouterLink :to="`/account/teams/${data.item.teamId}/submissions`"
              >查看当前招募提交记录（限当前队长）</RouterLink
            >
          </p>
          <RouterLink to="/account/team-memberships">查看本人的成员关系</RouterLink></template
        >
        <template v-if="data.item.state !== 'PENDING'"
          ><h3>处理记录</h3>
          <p>{{ formatTime(data.item.closedAt) }}</p>
          <p class="team-text">{{ data.item.closeReason }}</p></template
        >
        <template v-else
          ><p v-if="data.item.deadlinePassed">
            已到期，不能接受；当事人仍可撤回或拒绝，读取不等于后台已自动结案。
          </p>
          <p v-else-if="!data.item.contextValid">
            团队或原成员关系已变化，不能接受；请保留历史并重新核对。
          </p>
          <p v-if="data.contextError">
            最新队内信息暂不可读：{{ data.contextError }}。不能据旧信息接受，请重新读取。
          </p>
          <form
            v-if="(sender || recipient) && !saved"
            class="team-form transfer-action"
            @submit.prevent="respond"
          >
            <fieldset :disabled="busy || blocked">
              <legend>{{ sender ? '撤回转让意向' : '回应转让意向' }}</legend>
              <template v-if="recipient"
                ><label for="transfer-decision">处理方式</label
                ><select id="transfer-decision" v-model="decision" required>
                  <option value="" disabled>请选择处理方式</option>
                  <option value="accept" :disabled="!canAccept">接受并接任</option>
                  <option value="reject">拒绝转让</option>
                </select></template
              >
              <p v-if="action === 'accept'">
                接受后原队长仍在队，成员岗位不重排；招募暂停且待审取消。请确认愿意承担队长职责，并核对原有岗位内容后重新提交审核。
                <span class="transfer-version">当前团队版本 {{ data.roster?.teamVersion }}。</span>
              </p>
              <label for="transfer-reason">处理说明（最多800字符）</label
              ><textarea
                id="transfer-reason"
                v-model="reason"
                required
                maxlength="800"
                rows="3"
              /><label class="team-confirm"
                ><input v-model="confirmed" type="checkbox" required />{{
                  action === 'accept'
                    ? '确认接任队长，并暂停招募等待重新审核'
                    : sender
                      ? '确认撤回本次转让'
                      : '确认拒绝本次转让'
                }}</label
              ><ElButton
                :type="action === 'accept' ? 'primary' : 'default'"
                native-type="submit"
                :loading="busy"
                :disabled="
                  !action ||
                  !reason.trim() ||
                  !confirmed ||
                  busy ||
                  blocked ||
                  (action === 'accept' && !canAccept)
                "
                >{{
                  action === 'accept' ? '确认接受转让' : sender ? '确认撤回转让' : '确认拒绝转让'
                }}</ElButton
              >
            </fieldset>
            <p v-if="blocked" role="status">状态或权限已变化，请成功读取最新转让后重新确认。</p>
          </form></template
        >
      </section></ReadState
    >
  </div>
</template>
