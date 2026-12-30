<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { ElButton } from 'element-plus'
import { recruitmentReviewApi, type RecruitmentReadiness } from './api'
import { useSessionStore } from '../../../stores/session'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { formatTime } from '../../competition/moderation/actionKeys'
const props = defineProps<{
  id: string
  reviewVersion: number
  submittedVersion: number
  disabled?: boolean
}>()
const emit = defineEmits<{ unavailable: [status: number, message: string] }>()
const session = useSessionStore(),
  busy = ref(false),
  error = ref(''),
  result = ref<RecruitmentReadiness | null>(null)
const reviewer = computed(
  () => session.user?.roles.some((role) => ['MODERATOR', 'ADMIN'].includes(role)) ?? false,
)
let generation = 0
watch(
  [
    () => session.user?.id,
    () => session.authGeneration,
    reviewer,
    () => props.id,
    () => props.reviewVersion,
    () => props.submittedVersion,
  ],
  () => {
    generation++
    busy.value = false
    result.value = null
    error.value = ''
  },
)
onBeforeUnmount(() => generation++)
const matches = computed(
  () =>
    !!result.value &&
    result.value.submissionId === props.id &&
    result.value.reviewVersion === props.reviewVersion &&
    result.value.teamVersion === props.submittedVersion &&
    Number.isSafeInteger(result.value.teamVersion) &&
    result.value.manualChecksRequired === true,
)
const passed = computed(
  () =>
    matches.value && result.value?.automaticChecksPassed === true && !result.value.issues.length,
)
const labels: Record<string, string> = {
  SOURCE_NOT_PUBLIC: '关联赛事当前不可公开读取，请核对是否暂停或归档。',
  SOURCE_RULES_CHANGED_OR_CLOSED: '赛事版本或参赛时间规则已变化，须重新核对来源。',
  TEAM_VERSION_CHANGED: '团队版本已变化，请重新读取任务。',
  TEAM_MEMBERSHIP_UNSUPPORTED: '当前成员关系不符合已支持的单队长检查条件。',
  RECRUITMENT_EXPIRED: '招募截止时间已到。',
  CAPACITY_OUTSIDE_RULES: '目标人数不符合当前赛事人数规则。',
  DEADLINE_AFTER_REGISTRATION: '招募截止晚于当前报名截止。',
  POSITIONS_INCOMPLETE: '岗位人数或队长主岗位不完整。',
  SKILL_UNAVAILABLE: '岗位引用的技能已停用或不可用。',
  SPORT_UNAVAILABLE: '团队运动项目当前已停用、不可用或不适用，请由队长核对后重新送审。',
  ESPORTS_REQUIREMENT_UNAVAILABLE: '岗位位置或段位量表已停用，需核对后重新送审。',
  GAME_REGION_UNAVAILABLE: '团队区服当前已停用、不可用或与平台不一致，请由队长核对后重新送审。',
  GAME_PLATFORM_UNAVAILABLE: '团队平台当前已停用、不可用或与游戏不一致，请由队长核对后重新送审。',
  GAME_UNAVAILABLE: '团队游戏当前已停用、不可用或不适用，请由队长核对后重新送审。',
  SPORT_POSITION_UNAVAILABLE: '岗位运动位置已停用、与项目不符或不可用，请由队长核对后重新送审。',
  SPORT_LEVEL_UNAVAILABLE: '岗位水平量表已停用、定义不完整或与项目不符，请由队长核对后重新送审。',
  SPORT_VENUE_UNAVAILABLE: '团队城市或场地已停用、不可用或不适用，请由队长核对后重新送审。',
  LOCATION_CITY_UNAVAILABLE: '岗位城市已停用、不可用或不适用当前领域，请由队长核对后重新送审。',
}
async function inspect() {
  if (busy.value || props.disabled || !reviewer.value || !session.user) return
  const mark = ++generation,
    actor = session.user.id,
    auth = session.authGeneration,
    id = props.id,
    version = props.reviewVersion,
    submitted = props.submittedVersion
  const current = () =>
    mark === generation &&
    actor === session.user?.id &&
    auth === session.authGeneration &&
    id === props.id &&
    version === props.reviewVersion &&
    submitted === props.submittedVersion &&
    reviewer.value
  busy.value = true
  result.value = null
  error.value = ''
  try {
    const value = await recruitmentReviewApi.readiness(id)
    if (current()) result.value = value
  } catch (cause) {
    if (current()) {
      error.value = errorMessage(cause)
      if (cause instanceof ApiError && [401, 403, 404].includes(cause.status))
        emit('unavailable', cause.status, error.value)
    }
  } finally {
    if (current()) busy.value = false
  }
}
</script>
<template>
  <section class="form-card team-content readiness-panel" aria-labelledby="readiness-heading">
    <h2 id="readiness-heading">批准前自动条件预检</h2>
    <p>主动检查当前来源、时间、人数、岗位及技能状态。预检不批准、不公开，也不保留席位。</p>
    <ElButton :loading="busy" :disabled="busy || disabled || !reviewer" @click="inspect"
      >检查当前自动条件</ElButton
    >
    <p v-if="busy" role="status">正在读取服务器当前条件…</p>
    <FeedbackAlert :message="error" />
    <div v-if="result" role="status">
      <h3>
        {{
          passed
            ? '本次自动检查未发现问题'
            : matches
              ? '本次检查发现待处理问题'
              : '检查结果需重新核对'
        }}
      </h3>
      <p>
        检查于 {{ formatTime(result.evaluatedAt) }} · 审核版本 {{ result.reviewVersion }} · 团队版本
        {{ result.teamVersion }}
      </p>
      <p v-if="!matches">结果与当前页面版本或约定不一致，请重新读取任务后再检查。</p>
      <ul v-if="result.issues.length">
        <li v-for="(code, index) in result.issues" :key="index">
          {{
            Object.hasOwn(labels, code)
              ? labels[code]
              : '存在未识别的检查项，请人工核对，不能据此批准。'
          }}
        </li>
      </ul>
      <p v-else-if="!passed">服务器未给出可确认的通过结果，请重新核对。</p>
    </div>
    <p>
      <strong>仍需人工审查来源、参赛资格、内容及领域规则。</strong
      >结果仅代表检查时刻，数据变化后须重新检查，不能作为批准凭证。
    </p>
  </section>
</template>
