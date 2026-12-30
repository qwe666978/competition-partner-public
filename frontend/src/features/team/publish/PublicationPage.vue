<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { moderationApi } from '../../competition/moderation/api'
import { actionKeys, formatTime } from '../../competition/moderation/actionKeys'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { useTeamCreation } from '../../competition/discovery/participation'
import ReadState from '../../competition/moderation/ReadState.vue'
import RecruitmentSnapshot from '../submissions/RecruitmentSnapshot.vue'
import { submissionApi, type SubmissionReceipt } from '../submissions/api'
import PublicationSteps from './PublicationSteps.vue'
import MatchingChecklist from './MatchingChecklist.vue'
import { previewDraft } from './api'
import { usePublishScratch } from './scratch'
import '../team.css'

const route = useRoute()
const id = computed(() => String(route.params.id ?? ''))
const base = computed(() => `/account/teams/${encodeURIComponent(id.value)}`)
const step = ref<4 | 5 | 6>(4)
const heading = ref<HTMLElement>()
const confirmed = ref(false)
const busy = ref(false)
const conflict = ref(false)
const message = ref('')
const receipt = ref<SubmissionReceipt>()
const keys = actionKeys()
const scratch = usePublishScratch()

async function load() {
  const preview = await previewDraft(id.value)
  const team = preview.team
  const source = await moderationApi.publicDetail(team.scopeId).catch((cause: unknown) => {
    if (cause instanceof ApiError && cause.status === 404) return null
    throw cause
  })
  return {
    preview,
    team,
    source,
    unfinished: !!scratch.restore('positions', team.id, String(team.version)),
  }
}
const { session, data, error, loading, status, capture, current, retry, reload } = usePageRead(
  load,
  { private: true, key: () => id.value },
)
const { block } = useTeamCreation(computed(() => data.value?.source ?? null))
watch([() => session.user?.id, () => session.authGeneration, id], () => {
  keys.clear()
  receipt.value = undefined
  busy.value = false
  message.value = ''
  confirmed.value = conflict.value = false
  step.value = 4
})
watch(data, () => {
  step.value = 4
  confirmed.value = conflict.value = false
  message.value = ''
})
const obstacle = computed(() => {
  if (!data.value) return ''
  const { team, preview, source, unfinished } = data.value
  if (team.lifecycle !== 'ACTIVE' || team.reviewStatus !== 'DRAFT')
    return '当前团队没有可编辑的招募草稿，请核对最近的提交记录。'
  if (!source || source.revisionId !== team.competitionRevisionId)
    return '关联赛事暂不可用或已更新，请先核对赛事来源。'
  if (block.value) return block.value
  if (unfinished) return '当前标签页还有未保存的岗位修改，请先返回设置岗位，保存或明确丢弃修改。'
  if (!preview.cooperationMode || !preview.captainPositionCode || !preview.positions.length)
    return '请先保存岗位、队长主岗位和合作方式。'
  if (
    team.memberCount < 1 ||
    team.memberCount > team.capacity ||
    preview.positions.reduce((sum, p) => sum + p.targetCount, 0) !== team.capacity
  )
    return '请核对团队容量和各岗位人数。'
  if (!validDeadline()) return '请先更新招募截止时间。'
  return ''
})
function validDeadline() {
  const value = data.value
  if (!value?.source?.content.registrationClosesAt) return false
  const deadline = Date.parse(value.team.recruitmentDeadline)
  return deadline > Date.now() && deadline <= Date.parse(value.source.content.registrationClosesAt)
}
const locked = computed(
  () => busy.value || loading.value || !!receipt.value || conflict.value || !!obstacle.value,
)
async function move(next: 4 | 5 | 6) {
  if (locked.value || !data.value || Math.abs(step.value - next) !== 1) return
  step.value = next
  confirmed.value = false
  message.value = ''
  await nextTick()
  heading.value?.focus()
}
async function submit() {
  if (locked.value || !data.value || !session.user || step.value !== 6 || !confirmed.value) return
  if (!validDeadline()) {
    message.value = '截止时间已过，请重新读取。'
    conflict.value = true
    return
  }
  const before = capture()
  const body = { expectedVersion: data.value.team.version, eligibilityAcknowledged: true }
  busy.value = true
  message.value = ''
  try {
    // 同一份预览、同一次确认。服务器仍会在事务中重查队长、版本、成员、赛事和领域要求。
    const result = await submissionApi.submit(
      id.value,
      body,
      keys.forRequest('recruitment-submit', id.value, body),
    )
    if (!current(before)) return
    receipt.value = result
    confirmed.value = false
    await nextTick()
    heading.value?.focus()
  } catch (cause) {
    if (!current(before)) return
    if (cause instanceof ApiError && [401, 403, 404].includes(cause.status)) {
      data.value = null
      error.value = errorMessage(cause)
      status.value = cause.status
      keys.clear()
    } else if (cause instanceof ApiError && cause.status === 409) {
      conflict.value = true
      confirmed.value = false
      message.value = errorMessage(cause) + ' 请重新读取并核对最新内容。'
    } else message.value = errorMessage(cause)
  } finally {
    if (current(before)) busy.value = false
  }
}
</script>
<template>
  <div class="page-container account-page moderation-page publish-page">
    <div class="breadcrumb">
      <RouterLink to="/account/teams">我的团队</RouterLink><span>/</span>
      <RouterLink :to="base">团队详情</RouterLink><span>/</span><span>发布招募</span>
    </div>
    <div class="page-title-row">
      <h1 ref="heading" tabindex="-1">
        {{
          receipt
            ? '已提交审核'
            : step === 6
              ? '确认提交审核'
              : step === 5
                ? '预览招募'
                : '发布招募'
        }}
      </h1>
      <ElButton v-if="session.user && !receipt" :disabled="busy || loading" @click="reload"
        >重新读取工作稿</ElButton
      >
    </div>
    <PublicationSteps :step="step" />
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="retry"
    >
      <section v-if="receipt" class="form-card team-content" role="status">
        <h2>招募已提交待处理，仍未公开。</h2>
        <p>工作稿已冻结。审核结果可在提交记录中查看，官方报名仍需另行完成。</p>
        <RouterLink :to="`${base}/submissions/${receipt.id}`" class="button-link primary"
          >查看本次提交</RouterLink
        >
      </section>
      <template v-else-if="data">
        <section class="publish-meta">
          <strong>{{ data.team.name }}</strong>
          <span
            >{{ data.source?.content.title ?? '关联赛事待核对' }} · 工作稿第
            {{ data.team.version }} 版 · 截止 {{ formatTime(data.team.recruitmentDeadline) }}</span
          >
        </section>
        <section v-if="obstacle" class="form-card team-content">
          <p role="status">{{ obstacle }}</p>
          <div class="publish-actions">
            <RouterLink class="text-link" :to="base + '/recruitment'">返回设置岗位</RouterLink>
            <RouterLink class="text-link" :to="base + '/source-migration'">核对赛事来源</RouterLink>
            <RouterLink class="text-link" :to="base + '/submissions'">查看提交记录</RouterLink>
          </div>
        </section>
        <template v-else>
          <MatchingChecklist v-if="step === 4" :preview="data.preview" />
          <template v-if="step === 5">
            <p>
              以下是已保存的招募与匹配要求，仅供送审前核对。实际展示范围以审核结果与访问权限为准。
            </p>
            <RecruitmentSnapshot :snapshot="data.preview" />
          </template>
          <form v-if="step === 6" class="form-card team-form" @submit.prevent="submit">
            <h2>最后核对</h2>
            <p>
              已保存 {{ data.preview.positions.length }} 个岗位，团队容量
              {{ data.team.capacity }} 人（含队长）。
            </p>
            <p class="team-text">
              {{ data.source?.content.eligibilityText || '请向主办方核对参赛资格。' }}
            </p>
            <p>
              提交会冻结这一版工作稿。复审期间暂停旧招募公开和新入队，撤回或驳回都不会恢复旧版。已关闭招募不会重开。站内组队不等于官方报名。
            </p>
            <p v-if="data.preview.omittedPositionCodes.length">
              有
              {{ data.preview.omittedPositionCodes.length }}
              个停用岗位，将在本次审核通过后正式退役，原编码不能复用。
            </p>
            <label class="team-confirm"
              ><input
                v-model="confirmed"
                type="checkbox"
                :disabled="locked"
              />我已核对该版招募、成员岗位及参赛资格，确认提交审核</label
            >
            <FeedbackAlert :message="message" />
            <div class="publish-actions">
              <ElButton :disabled="locked" @click="move(5)">返回预览</ElButton>
              <ElButton
                type="primary"
                native-type="submit"
                :disabled="locked || !confirmed"
                :loading="busy"
                >确认提交审核</ElButton
              >
            </div>
          </form>
          <div v-else class="publish-actions">
            <RouterLink :to="base + '/recruitment'" class="text-link">返回设置岗位</RouterLink>
            <ElButton v-if="step === 5" @click="move(4)">修改匹配要求</ElButton>
            <ElButton type="primary" @click="move(step === 4 ? 5 : 6)">{{
              step === 4 ? '下一步 · 预览招募' : '核对完成，前往确认'
            }}</ElButton>
          </div>
        </template>
      </template>
    </ReadState>
  </div>
</template>
<style scoped>
.publish-page {
  max-width: 1000px;
}
.publish-actions,
.publish-meta {
  display: flex;
  gap: 18px;
  flex-wrap: wrap;
  align-items: center;
  margin: 20px 0;
}
.publish-actions {
  justify-content: flex-end;
}
.publish-meta {
  color: var(--muted);
  overflow-wrap: anywhere;
}
.publish-meta strong {
  color: var(--ink);
}
.publish-page h1:focus {
  outline: none;
}
.publish-page :deep(.form-card) {
  max-width: none;
}
</style>
