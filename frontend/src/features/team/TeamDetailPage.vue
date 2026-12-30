<script setup lang="ts">
import NavigationGroup from '../../components/NavigationGroup.vue'

import TeamRequirementLinks from './TeamRequirementLinks.vue'
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { teamApi } from './api'
import { ApiError, errorMessage } from '../../api/http'
import FeedbackAlert from '../../components/FeedbackAlert.vue'
import { usePageRead } from '../competition/moderation/usePageRead'
import ReadState from '../competition/moderation/ReadState.vue'
import { actionKeys, formatTime } from '../competition/moderation/actionKeys'
import './team.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const reason = ref(''),
  confirmed = ref(false),
  busy = ref(false),
  saved = ref(false),
  conflict = ref(false),
  feedback = ref(''),
  keys = actionKeys()
const { session, data, loading, error, status, capture, current, reload, retry } = usePageRead(
  () => teamApi.detail(id.value),
  { private: true, key: () => id.value },
)
const disabled = computed(
  () =>
    busy.value || saved.value || conflict.value || loading.value || !!error.value || !session.user,
)
const canDissolve = computed(
  () =>
    data.value?.lifecycle === 'ACTIVE' &&
    Number.isInteger(data.value.memberCount) &&
    data.value.memberCount > 0,
)
const irreversible = ref(false)
watch([() => session.user?.id, () => session.authGeneration, id], () => {
  reason.value = ''
  confirmed.value = false
  irreversible.value = false
  busy.value = false
  saved.value = false
  conflict.value = false
  feedback.value = ''
  keys.clear()
})
watch([() => data.value?.version, () => data.value?.memberCount, reason], () => {
  confirmed.value = false
  irreversible.value = false
})
async function readCurrent() {
  if (busy.value) return
  const snapshot = capture()
  confirmed.value = irreversible.value = false
  await reload()
  if (current(snapshot) && !error.value) {
    conflict.value = false
    confirmed.value = false
    if (saved.value && data.value?.lifecycle === 'DISSOLVED')
      feedback.value = '团队已解散，所有有效成员资格已释放，历史保留。'
    else if (!saved.value) feedback.value = ''
  }
}
async function dissolve() {
  if (
    !data.value ||
    !canDissolve.value ||
    !confirmed.value ||
    !irreversible.value ||
    !reason.value.trim() ||
    reason.value.trim().length > 800 ||
    disabled.value
  )
    return
  const snapshot = capture(),
    body = { expectedVersion: data.value.version, reason: reason.value.trim() }
  busy.value = true
  feedback.value = ''
  try {
    await teamApi.dissolve(id.value, body, keys.forRequest('team-dissolve', id.value, body))
    if (!current(snapshot)) return
    saved.value = true
    await reload()
    if (current(snapshot))
      feedback.value = error.value
        ? '解散已保存，但最新记录未读取，请刷新，不要重复提交。'
        : '团队已解散，所有有效成员资格已释放，历史保留。'
  } catch (cause) {
    if (current(snapshot)) {
      feedback.value = errorMessage(cause)
      conflict.value = cause instanceof ApiError && cause.status === 409
      if (cause instanceof ApiError && [401, 403, 404].includes(cause.status)) {
        status.value = cause.status
        error.value = feedback.value
        data.value = null
        confirmed.value = irreversible.value = false
      }
    }
  } finally {
    if (current(snapshot)) busy.value = false
  }
}
</script>
<template>
  <div class="page-container account-page moderation-page team-detail-page">
    <div class="breadcrumb">
      <RouterLink to="/account/teams">我的团队</RouterLink><span>/</span><span>团队详情</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>私有团队 #{{ id }}</h1>
        <p>本管理页仅队长本人可查看；已审招募按实时条件公开，站内组队不等于官方报名。</p>
      </div>
      <ElButton :disabled="busy || loading" @click="readCurrent">读取最新团队</ElButton>
    </div>
    <FeedbackAlert :message="feedback" :type="saved ? (error ? 'warning' : 'success') : 'error'" />
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.user ? readCurrent() : retry()"
      ><section v-if="data" class="form-card team-content">
        <h2>{{ data.name }}</h2>
        <p>
          {{
            data.lifecycle === 'ACTIVE'
              ? '有效团队'
              : data.lifecycle === 'COMPLETED'
                ? '队长已标记站内合作完成'
                : data.lifecycle === 'DISSOLVED'
                  ? '已解散 · 历史保留'
                  : '状态待确认'
          }}
          · {{ data.memberCount }}/{{ data.capacity }}人（含队长）
        </p>
        <p class="team-text" role="status">
          {{
            data.recruitmentStatus === 'OPEN'
              ? '招募开关：开启（仍须满足审核、截止及席位等条件）'
              : data.recruitmentStatus === 'CLOSED'
                ? '招募已关闭'
                : '招募状态待确认'
          }}
        </p>
        <p
          v-if="data.lifecycle === 'ACTIVE' && data.recruitmentStatus === 'CLOSED'"
          class="team-text"
        >
          团队与现有成员保留，不能新增申请、邀请或入队。当前版本暂不支持重新开放招募。
        </p>
        <NavigationGroup title="招募与成员" name="team-sections">
          <div class="action-rows">
            <div>
              <strong>队员</strong>
              <RouterLink v-if="data.lifecycle === 'ACTIVE'" :to="`/account/teams/${id}/members`"
                >查看队内成员</RouterLink
              >
              <RouterLink :to="`/account/teams/${id}/applications`">入队申请</RouterLink>
              <template v-if="data.lifecycle === 'ACTIVE' && data.recruitmentStatus === 'OPEN'">
                <RouterLink :to="`/account/teams/${id}/invitations/new`">发出邀请</RouterLink>
                <RouterLink :to="`/account/teams/${id}/recommendations`">推荐队友</RouterLink>
              </template>
            </div>
            <div>
              <strong>招募</strong>
              <RouterLink :to="`/account/teams/${id}/recruitment`">私有草稿</RouterLink>
              <RouterLink :to="`/account/teams/${id}/submissions`">提交记录</RouterLink>
              <RouterLink
                v-if="data.lifecycle === 'ACTIVE' && !saved"
                :to="`/account/teams/${id}/source-migration`"
                >核对赛事来源</RouterLink
              >
              <RouterLink
                v-if="
                  data.lifecycle === 'ACTIVE' &&
                  data.reviewStatus === 'APPROVED' &&
                  Number.isSafeInteger(data.memberCount) &&
                  data.memberCount > 0 &&
                  !saved
                "
                :to="`/account/teams/${id}/recruitment/revise`"
                >开启招募修订</RouterLink
              >
            </div>
          </div>
        </NavigationGroup>
        <p v-if="data.lifecycle === 'ACTIVE' && data.reviewStatus === 'DRAFT'">
          <RouterLink :to="`/account/teams/${id}/publish`" class="button-link primary"
            >继续发布招募</RouterLink
          >
        </p>
        <NavigationGroup title="合作资料与岗位要求" name="team-sections">
          <TeamRequirementLinks :team-id="id" :category="data.categoryCode" />
        </NavigationGroup>
        <NavigationGroup
          v-if="data.lifecycle === 'ACTIVE'"
          title="团队状态与交接"
          name="team-sections"
          class="team-actions"
          ><p v-if="data.lifecycle === 'ACTIVE' && data.recruitmentStatus === 'OPEN'">
            <RouterLink :to="`/account/teams/${id}/close-recruitment`">关闭招募</RouterLink>
          </p>
          <p v-if="canDissolve && !saved && ['OPEN', 'CLOSED'].includes(data.recruitmentStatus)">
            <RouterLink :to="`/account/teams/${id}/complete`" class="text-link"
              >标记站内合作完成</RouterLink
            >
          </p>
          <p v-if="data.lifecycle === 'ACTIVE'">
            <RouterLink :to="`/account/teams/${id}/captain-transfer`" class="text-link"
              >发起队长转让</RouterLink
            >
          </p></NavigationGroup
        >

        <h3>合作目标</h3>
        <p class="team-text">
          建队来源 #{{ data.creationCompetitionRevisionId ?? '待核对' }} · 当前工作稿来源 #{{
            data.competitionRevisionId
          }}
        </p>

        <p class="team-text">{{ data.goal }}</p>
        <p>
          招募截止 {{ formatTime(data.recruitmentDeadline) }} · 创建于
          {{ formatTime(data.createdAt) }}
        </p>
        <RouterLink :to="`/competitions/${data.scopeId}`" class="text-link"
          >查看关联赛事（可能正在复核或已归档）</RouterLink
        >
        <form
          v-if="canDissolve && !saved"
          class="team-form team-dissolution-form"
          @submit.prevent="dissolve"
        >
          <fieldset :disabled="disabled" aria-describedby="team-end-impact team-end-consequences">
            <legend>解散团队</legend>
            <p id="team-end-impact" role="status">
              当前将结束 {{ data.memberCount }} 人的有效成员关系（含队长）。
            </p>
            <p id="team-end-consequences">
              解散不能撤销。所有当前成员的本届次赛道资格将释放，待处理申请、邀请和队长转让失效，待审招募取消；成员历史保留，相关用户会收到站内通知。这不代表官方退赛，也不改变他人的履历公开设置。
            </p>
            <label for="team-end-reason">解散原因（最多800字符）</label
            ><textarea
              id="team-end-reason"
              v-model="reason"
              maxlength="800"
              rows="3"
              required
            /><label class="team-confirm"
              ><input v-model="confirmed" type="checkbox" />确认解散并释放有效成员资格</label
            ><label class="team-confirm"
              ><input
                v-model="irreversible"
                type="checkbox"
              />我了解此操作不能撤销，且不代表官方退赛</label
            ><ElButton
              type="danger"
              native-type="submit"
              :loading="busy"
              :disabled="
                !confirmed ||
                !irreversible ||
                !reason.trim() ||
                reason.trim().length > 800 ||
                disabled
              "
              >解散团队</ElButton
            >
          </fieldset>
          <p v-if="conflict" role="status">状态已变化，请读取最新团队后重新确认。</p>
        </form>
        <div v-else-if="data.lifecycle === 'COMPLETED'">
          <h3>站内合作完成记录</h3>
          <p class="team-text">{{ data.endReason }}</p>
          <p>{{ formatTime(data.endedAt) }}</p>
          <p>有效资格已释放，历史保留。此标记不是官方参赛或获奖证明，不自动取得评价资格。</p>
        </div>
        <div v-else-if="data.lifecycle === 'DISSOLVED'">
          <h3>解散记录</h3>
          <p class="team-text">{{ data.endReason }}</p>
          <p>{{ formatTime(data.endedAt) }}</p>
          <p>有效资格已释放；再次组队须重新检查赛事规则和截止。</p>
        </div>
      </section></ReadState
    >
  </div>
</template>
