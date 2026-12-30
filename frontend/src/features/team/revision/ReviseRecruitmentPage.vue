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
const confirmed = ref(false),
  busy = ref(false),
  blocked = ref(false),
  saved = ref(false),
  feedback = ref(''),
  keys = actionKeys()
const canBegin = computed(
  () =>
    data.value?.lifecycle === 'ACTIVE' &&
    data.value.reviewStatus === 'APPROVED' &&
    Number.isSafeInteger(data.value.memberCount) &&
    data.value.memberCount > 0 &&
    ['OPEN', 'CLOSED'].includes(data.value.recruitmentStatus) &&
    Number.isSafeInteger(data.value.version) &&
    data.value.version > 0,
)
const working = computed(
  () => data.value?.lifecycle === 'ACTIVE' && data.value.reviewStatus === 'DRAFT',
)
const disabled = computed(
  () =>
    busy.value || blocked.value || saved.value || loading.value || !!error.value || !session.user,
)
const feedbackType = computed(() =>
  saved.value ? (working.value && !error.value ? 'success' : 'warning') : 'error',
)
const success = '私有招募修订已开启。提交复审前不会替换原已审公开内容。'
watch([id, () => session.user?.id, () => session.authGeneration], () => {
  confirmed.value = busy.value = blocked.value = saved.value = false
  feedback.value = ''
  keys.clear()
})
watch(
  [
    () => data.value?.version,
    () => data.value?.memberCount,
    () => data.value?.reviewStatus,
    () => data.value?.lifecycle,
    () => data.value?.recruitmentStatus,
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
    if (saved.value && working.value) feedback.value = success
    else if (!saved.value) feedback.value = ''
  }
}
async function begin() {
  if (!data.value || !canBegin.value || disabled.value || !confirmed.value) return
  const snapshot = capture(),
    body = { expectedVersion: data.value.version }
  busy.value = true
  feedback.value = ''
  try {
    await teamApi.reviseRecruitment(
      id.value,
      body,
      keys.forRequest('recruitment-revise', id.value, body),
    )
    if (!current(snapshot)) return
    saved.value = true
    await reload()
    if (current(snapshot))
      feedback.value =
        working.value && !error.value
          ? success
          : '开启修订已保存，但最新状态尚未核对。请重新读取，不要重复提交。'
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
          keys.clear()
        }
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
      <RouterLink to="/account/teams">我的团队</RouterLink><span>/</span
      ><RouterLink :to="`/account/teams/${id}`">团队详情</RouterLink><span>/</span
      ><span>开启招募修订</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>开启招募修订</h1>
        <p>先编辑私有工作稿，再单独确认提交复审。</p>
      </div>
      <ElButton :disabled="busy || loading" @click="refresh">读取最新修订状态</ElButton>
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
        <p>当前有效成员 {{ data.memberCount }} 人（含队长）。</p>
        <p class="team-text" id="revision-policy">
          开启和私有保存不会替换原已审公开内容。提交复审后，旧招募暂停公开和新入队；撤回或驳回不恢复旧版，新的审核通过后才恢复。
        </p>
        <p class="team-text" id="revision-limits">
          现有成员和历史保留；请保留已审岗位编码与当前队长主岗位。已关闭招募不会自动重开。修订不代表官方报名或资格核验。
        </p>
        <form
          v-if="canBegin && !saved"
          class="team-form revision-begin-form"
          @submit.prevent="begin"
        >
          <fieldset :disabled="disabled" aria-describedby="revision-policy revision-limits">
            <legend>确认开启私有工作稿</legend>
            <label class="team-confirm"
              ><input
                v-model="confirmed"
                type="checkbox"
              />我已了解复审暂停时点和修改限制，确认开启私有修订</label
            >
            <ElButton
              native-type="submit"
              type="primary"
              :loading="busy"
              :disabled="disabled || !confirmed"
              >开启私有修订</ElButton
            >
          </fieldset>
          <p v-if="blocked" role="status">状态已变化，请成功读取最新状态后重新确认。</p>
        </form>
        <template v-else-if="working">
          <h3>已有私有工作稿</h3>
          <p>
            无需重复开启。先核对并保存内容，再从提交记录单独确认复审；实际是否公开由服务端实时条件决定。
          </p>
          <p>
            <RouterLink :to="`/account/teams/${id}/recruitment`" class="text-link"
              >编辑私有工作稿</RouterLink
            >
          </p>
          <p>
            <RouterLink :to="`/account/teams/${id}/submissions`" class="text-link"
              >查看与提交复审</RouterLink
            >
          </p>
        </template>
        <p v-else-if="data.reviewStatus === 'PENDING'">
          已有待处理提交，工作稿已冻结，请从提交记录查看进度。
        </p>
        <p v-else>当前状态不能在本页开启修订。已保存的操作无需重复提交，请重新读取核对。</p>
        <p v-if="data.memberCount > 1">
          多人修订须保留现有成员及岗位；总容量和各岗位目标不能低于实际占用，保存时由服务器重新核对。
        </p>
        <RouterLink :to="`/account/teams/${id}`" class="text-link">返回团队详情</RouterLink>
      </section>
    </ReadState>
  </div>
</template>
