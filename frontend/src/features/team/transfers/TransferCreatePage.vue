<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { transferApi, type Receipt } from './api'
import { membershipApi } from '../memberships/api'
import { teamApi } from '../api'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import ReadState from '../../competition/moderation/ReadState.vue'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { actionKeys } from '../../competition/moderation/actionKeys'
import '../team.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? '')),
  page = ref(1)
const { session, data, loading, error, status, reload, retry, capture, current } = usePageRead(
  async () => {
    const [team, roster] = await Promise.all([
      teamApi.detail(id.value),
      membershipApi.roster(id.value, page.value),
    ])
    return { team, roster }
  },
  { private: true, key: () => `${id.value}:${page.value}` },
)
const target = ref(''),
  message = ref(''),
  confirmed = ref(false),
  busy = ref(false),
  blocked = ref(false),
  feedback = ref(''),
  actionStatus = ref(0),
  receipt = ref<Receipt | null>(null),
  keys = actionKeys()
watch([id, page, () => session.user?.id, () => session.authGeneration], () => {
  target.value = ''
  message.value = ''
  confirmed.value = false
  busy.value = false
  blocked.value = false
  feedback.value = ''
  actionStatus.value = 0
  receipt.value = null
  keys.clear()
})
watch([target, message, () => data.value?.roster.teamVersion], () => {
  confirmed.value = false
})
const candidates = computed(
  () =>
    data.value?.roster.items.filter((m) => m.role === 'MEMBER' && m.userId !== session.user?.id) ??
    [],
)
const permitted = computed(
  () =>
    data.value?.roster.canManageMembers === true &&
    data.value.team.lifecycle === 'ACTIVE' &&
    Number.isSafeInteger(data.value.roster.teamVersion) &&
    data.value.roster.teamVersion > 0,
)
async function refresh() {
  if (busy.value) return
  const snapshot = capture()
  await reload()
  if (current(snapshot) && !error.value) {
    blocked.value = false
    actionStatus.value = 0
    confirmed.value = false
    target.value = ''
  }
}
async function create() {
  if (
    !data.value ||
    !permitted.value ||
    !candidates.value.some((m) => m.membershipId === target.value) ||
    !message.value.trim() ||
    message.value.trim().length > 800 ||
    !confirmed.value ||
    busy.value ||
    blocked.value ||
    receipt.value ||
    loading.value ||
    error.value
  )
    return
  const snapshot = capture(),
    body = {
      expectedTeamVersion: data.value.roster.teamVersion,
      targetMembershipId: target.value,
      message: message.value.trim(),
    }
  busy.value = true
  feedback.value = ''
  try {
    const result = await transferApi.create(
      id.value,
      body,
      keys.forRequest('transfer-create', id.value, body),
    )
    if (current(snapshot)) {
      receipt.value = result
      feedback.value = '转让意向已记录，当前队长尚未更换。请等待接收者明确回应。'
    }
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
      <RouterLink :to="`/account/teams/${id}/members`">队内成员</RouterLink><span>/</span
      ><span>发起队长转让</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>发起队长转让</h1>
        <p>仅当前队长可发给在队普通成员，每队最多一份待处理意向，有效期24小时。</p>
      </div>
      <ElButton :disabled="busy || loading" @click="refresh">读取最新队伍</ElButton>
    </div>
    <FeedbackAlert :message="feedback" :type="receipt ? 'success' : 'error'" />
    <ReadState
      :loading="loading || session.loading"
      :error="actionStatus ? feedback : error || session.error"
      :status="actionStatus || status"
      :login="!session.user && !session.error"
      @retry="session.user ? refresh() : retry()"
      ><section v-if="data" class="form-card membership-content">
        <template v-if="receipt"
          ><h2>转让意向已记录</h2>
          <RouterLink :to="`/account/captain-transfers/${receipt.id}`" class="button-link primary"
            >查看本次转让</RouterLink
          ></template
        >
        <template v-else-if="permitted"
          ><p>
            接收者接受后会成为当前队长，你仍在队；成员与岗位不重排。公开招募暂停、待审提交取消并保留历史，须新队长核对后重提审核。
          </p>
          <form class="team-form transfer-create" @submit.prevent="create">
            <fieldset :disabled="busy || blocked">
              <legend>选择接任成员</legend>
              <label for="transfer-target">本页接任成员</label
              ><select id="transfer-target" v-model="target" required>
                <option value="" disabled>请选择一位普通成员</option>
                <option
                  v-for="member in candidates"
                  :key="member.membershipId"
                  :value="member.membershipId"
                >
                  {{ member.nickname }}（成员关系 #{{ member.membershipId }}）
                </option>
              </select>
              <p v-if="!candidates.length">本页没有可选的普通成员，可翻页查看。</p>
              <label for="transfer-message">转让说明（最多800字符）</label
              ><textarea
                id="transfer-message"
                v-model="message"
                required
                maxlength="800"
                rows="3"
              /><label class="team-confirm"
                ><input
                  v-model="confirmed"
                  type="checkbox"
                  required
                />确认向所选成员发出转让意向，不立即更换队长</label
              ><ElButton
                type="primary"
                native-type="submit"
                :loading="busy"
                :disabled="!target || !message.trim() || !confirmed || blocked || busy"
                >发送转让意向</ElButton
              >
            </fieldset>
            <p v-if="blocked" role="status">状态或权限已变化，请读取最新队伍后重新选择。</p>
          </form>
          <div class="submission-pagination">
            <ElButton :disabled="page <= 1 || busy" @click="page--">上一页成员</ElButton
            ><span
              >第{{ data.roster.page }}页 · 共{{ data.roster.total }}人，翻页会清除当前选择。</span
            ><ElButton
              :disabled="page * data.roster.size >= data.roster.total || busy"
              @click="page++"
              >下一页成员</ElButton
            >
          </div></template
        >
        <template v-else
          ><h2>当前无法发起转让</h2>
          <p>需要当前有效队伍的队长权限；请读取最新队伍。</p></template
        >
      </section></ReadState
    >
  </div>
</template>
