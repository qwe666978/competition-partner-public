<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { membershipApi, type Member } from './api'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { formatTime, actionKeys } from '../../competition/moderation/actionKeys'
import '../team.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? '')),
  page = ref(1)
const { session, data, loading, error, status, reload, retry, capture, current } = usePageRead(
  () => membershipApi.roster(id.value, page.value),
  { private: true, key: () => `${id.value}:${page.value}` },
)
const selected = ref<Member | null>(null),
  reason = ref(''),
  confirmed = ref(false),
  busy = ref(false),
  blocked = ref(false),
  saved = ref(false),
  feedback = ref(''),
  actionStatus = ref(0),
  keys = actionKeys()
function clearSelection() {
  selected.value = null
  reason.value = ''
  confirmed.value = false
  saved.value = false
}
watch([id, page, () => session.user?.id, () => session.authGeneration], () => {
  clearSelection()
  busy.value = false
  blocked.value = false
  feedback.value = ''
  actionStatus.value = 0
  keys.clear()
})
watch(reason, () => {
  confirmed.value = false
})
function select(member: Member) {
  if (
    busy.value ||
    blocked.value ||
    data.value?.canManageMembers !== true ||
    member.role !== 'MEMBER' ||
    member.userId === session.user?.id
  )
    return
  clearSelection()
  selected.value = member
  feedback.value = ''
}
async function refresh() {
  if (busy.value) return
  const snapshot = capture()
  await reload()
  if (current(snapshot) && !error.value) {
    clearSelection()
    blocked.value = false
    actionStatus.value = 0
    feedback.value = ''
  }
}
async function remove() {
  if (
    !selected.value ||
    !data.value ||
    data.value.canManageMembers !== true ||
    selected.value.role !== 'MEMBER' ||
    selected.value.userId === session.user?.id ||
    !confirmed.value ||
    !reason.value.trim() ||
    busy.value ||
    blocked.value ||
    saved.value ||
    loading.value ||
    error.value
  )
    return
  const snapshot = capture(),
    target = selected.value.membershipId,
    body = { expectedTeamVersion: data.value.teamVersion, reason: reason.value.trim() }
  busy.value = true
  feedback.value = ''
  try {
    await membershipApi.remove(
      id.value,
      target,
      body,
      keys.forRequest('member-remove', `${id.value}:${target}`, body),
    )
    if (!current(snapshot)) return
    saved.value = true
    await reload()
    if (current(snapshot))
      feedback.value = error.value
        ? '移除已保存，但最新名单未读取，请重试读取，不要重复提交。'
        : '成员已移除，席位释放、历史保留，双方将收到站内通知。'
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
watch([id, () => session.user?.id, () => session.authGeneration], () => {
  page.value = 1
})
</script>
<template>
  <div class="page-container account-page moderation-page">
    <div class="breadcrumb">
      <RouterLink to="/account/team-memberships">我的成员关系</RouterLink><span>/</span
      ><span>队内成员</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>团队 #{{ id }} 的成员</h1>
        <p>仅当前在队成员可查看。队长计入人数，联系方式和其他人的离队历史不在此展示。</p>
      </div>
      <ElButton :disabled="loading || busy" @click="refresh">刷新队内名单</ElButton>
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
        <h2>当前有效成员 · {{ data.total }}人（含队长）</h2>
        <p v-if="data.canManageMembers">
          <RouterLink :to="`/account/teams/${id}/captain-transfer`">发起队长转让</RouterLink>
        </p>
        <p v-if="!data.items.length">当前页没有成员，请返回上一页或刷新名单。</p>
        <table v-else class="draft-table membership-table">
          <caption>
            团队 #{{
              id
            }}
            的当前成员名单
          </caption>
          <thead>
            <tr>
              <th scope="col">昵称</th>
              <th scope="col">队内角色</th>
              <th scope="col">岗位</th>
              <th scope="col">加入时间</th>
              <th scope="col">合作记录</th>
              <th v-if="data.canManageMembers" scope="col">成员管理</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="member in data.items" :key="member.membershipId">
              <td>{{ member.nickname }}</td>
              <td>{{ member.role === 'CAPTAIN' ? '队长' : '成员' }}</td>
              <td>{{ member.positionId ? `岗位 #${member.positionId}` : '未设置主岗位' }}</td>
              <td>{{ formatTime(member.joinedAt) }}</td>
              <td>
                <RouterLink
                  v-if="member.userId !== session.user?.id"
                  :to="`/account/teams/${id}/cooperation-windows/${member.userId}`"
                  :aria-label="`查看与${member.nickname}的合作窗口`"
                  >合作窗口</RouterLink
                >
                <span v-else>本人</span>
              </td>
              <td v-if="data.canManageMembers">
                <ElButton
                  v-if="member.role === 'MEMBER' && member.userId !== session.user?.id"
                  :disabled="busy || blocked"
                  :aria-label="`移除成员 ${member.nickname}`"
                  @click="select(member)"
                  >移除成员</ElButton
                ><span v-else>队长不可移除</span>
              </td>
            </tr>
          </tbody>
        </table>
        <div class="submission-pagination">
          <ElButton :disabled="page <= 1 || loading || busy" @click="page--">上一页</ElButton
          ><span>第{{ data.page }}页 · 共{{ data.total }}人</span
          ><ElButton :disabled="page * data.size >= data.total || loading || busy" @click="page++"
            >下一页</ElButton
          >
        </div>
        <form
          v-if="data.canManageMembers && selected && !saved"
          class="team-form removal-form"
          @submit.prevent="remove"
        >
          <fieldset :disabled="busy || blocked">
            <legend>移除普通成员</legend>
            <p>
              将移除
              <strong>{{ selected.nickname }}</strong>
              的这段成员关系。席位会释放，原因向本人展示，双方收到通知；历史与原申请保留，这不会取消官方报名。
            </p>
            <label for="member-removal-reason">移除原因（最多800字符）</label
            ><textarea
              id="member-removal-reason"
              v-model="reason"
              required
              maxlength="800"
              rows="3"
            />
            <label class="team-confirm"
              ><input
                v-model="confirmed"
                type="checkbox"
                required
              />确认移除这段成员关系并通知本人</label
            >
            <ElButton
              type="danger"
              native-type="submit"
              :loading="busy"
              :disabled="busy || blocked || !reason.trim() || !confirmed"
              >确认移除成员</ElButton
            >
          </fieldset>
          <p v-if="blocked" role="status">状态或权限已变化，请成功刷新名单后重新选择并确认。</p>
        </form>
      </section>
    </ReadState>
  </div>
</template>
