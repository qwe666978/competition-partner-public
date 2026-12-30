<script setup lang="ts">
import PublicationSteps from './publish/PublicationSteps.vue'
import { usePublishScratch } from './publish/scratch'
import { useTeamCreation } from '../competition/discovery/participation'
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { ApiError, errorMessage } from '../../api/http'
import FeedbackAlert from '../../components/FeedbackAlert.vue'
import { teamApi, type TeamReceipt } from './api'
import { moderationApi } from '../competition/moderation/api'
import { usePageRead } from '../competition/moderation/usePageRead'
import ReadState from '../competition/moderation/ReadState.vue'
import { actionKeys, formatTime } from '../competition/moderation/actionKeys'
import './team.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const scratch = usePublishScratch(),
  resumed = ref(false)
const name = ref(''),
  goal = ref(''),
  capacity = ref(2),
  deadline = ref(''),
  acknowledged = ref(false)
const busy = ref(false),
  conflict = ref(false),
  feedback = ref(''),
  receipt = ref<TeamReceipt | null>(null),
  keys = actionKeys()
const { session, data, loading, error, status, capture, current, reload, retry } = usePageRead(
  () => moderationApi.publicDetail(id.value),
  { private: true, key: () => id.value },
)
const { block, eligible } = useTeamCreation(data)
watch([() => session.user?.id, () => session.authGeneration, id], () => {
  resumed.value = false
  name.value = ''
  goal.value = ''
  deadline.value = ''
  acknowledged.value = false
  busy.value = false
  conflict.value = false
  feedback.value = ''
  receipt.value = null
  keys.clear()
})
watch(
  () => data.value?.revisionId,
  (version) => {
    acknowledged.value = false
    const previous =
      version && eligible.value ? scratch.restore('create', id.value, version) : undefined
    resumed.value = !!previous
    name.value = previous?.name ?? ''
    goal.value = previous?.goal ?? ''
    deadline.value = previous?.deadline ?? ''
    capacity.value = previous?.capacity ?? data.value?.content.minMembers ?? 2
  },
)
const typed = computed(
  () =>
    !!(
      name.value ||
      goal.value ||
      deadline.value ||
      capacity.value !== (data.value?.content.minMembers ?? 2)
    ),
)
watch([name, goal, capacity, deadline], () => {
  if (!data.value || !eligible.value || receipt.value || conflict.value) return
  if (typed.value)
    scratch.keep('create', id.value, data.value.revisionId, {
      name: name.value,
      goal: goal.value,
      capacity: capacity.value,
      deadline: deadline.value,
    })
  else scratch.forget('create', id.value)
})
async function readCurrent() {
  const snapshot = capture()
  await reload()
  if (current(snapshot) && !error.value) {
    conflict.value = false
    acknowledged.value = false
  }
}
async function submit() {
  if (
    !session.user ||
    !data.value ||
    !eligible.value ||
    busy.value ||
    receipt.value ||
    conflict.value ||
    !acknowledged.value
  )
    return
  const revision = Number(data.value.revisionId),
    date = new Date(deadline.value)
  if (
    !name.value.trim() ||
    !goal.value.trim() ||
    !deadline.value ||
    !Number.isFinite(date.getTime()) ||
    !Number.isSafeInteger(revision) ||
    revision < 1 ||
    !Number.isSafeInteger(capacity.value)
  ) {
    feedback.value = '请填写完整团队信息和有效时间；赛事编号异常时请重新读取。'
    return
  }
  if (
    capacity.value < (data.value.content.minMembers ?? 1) ||
    capacity.value > (data.value.content.maxMembers ?? 100) ||
    date.getTime() <= Date.now() ||
    date.getTime() > new Date(data.value.content.registrationClosesAt!).getTime()
  ) {
    feedback.value = '人数须符合赛事范围；招募截止须在未来且不晚于报名截止。'
    return
  }
  const snapshot = capture(),
    body = {
      expectedCompetitionRevisionId: revision,
      name: name.value.trim(),
      goal: goal.value.trim(),
      capacity: capacity.value,
      recruitmentDeadline: date.toISOString(),
      eligibilityAcknowledged: acknowledged.value,
    }
  busy.value = true
  feedback.value = ''
  try {
    const result = await teamApi.create(
      id.value,
      body,
      keys.forRequest('team-create', id.value, body),
    )
    if (current(snapshot)) {
      scratch.forget('create', id.value)
      receipt.value = result
    }
  } catch (cause) {
    if (current(snapshot)) {
      feedback.value = errorMessage(cause)
      conflict.value = cause instanceof ApiError && cause.status === 409
    }
  } finally {
    if (current(snapshot)) busy.value = false
  }
}
</script>
<template>
  <div class="page-container account-page moderation-page">
    <div class="breadcrumb">
      <RouterLink :to="`/competitions/${id}`">赛事详情</RouterLink><span>/</span
      ><span>创建私有团队</span>
    </div>
    <PublicationSteps :step="2" />
    <div class="page-title-row">
      <div>
        <h1>创建私有团队</h1>
        <p>创建即将你计入队长和有效成员；同一届次赛道只能保留一个有效团队关系。</p>
      </div>
      <ElButton :disabled="busy || !!receipt" @click="readCurrent">重新读取赛事</ElButton>
    </div>
    <FeedbackAlert :message="feedback" />
    <section v-if="receipt" class="form-card" role="status">
      <h2>私有团队已创建</h2>
      <p>队长已占用一个席位。招募尚未公开，也没有替你完成官方报名。</p>
      <RouterLink :to="`/account/teams/${receipt.id}/recruitment`" class="button-link primary"
        >下一步 · 设置岗位</RouterLink
      >
      <RouterLink :to="`/account/teams/${receipt.id}`" class="text-link">查看我的团队</RouterLink>
    </section>
    <ReadState
      v-else
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.user ? readCurrent() : retry()"
      ><section v-if="data" class="form-card team-content">
        <h2>{{ data.content.title }}</h2>
        <p>
          依据已审第{{ data.revisionNo }}版；报名截止：{{
            formatTime(data.content.registrationClosesAt)
          }}
        </p>
        <h3>参赛资格说明</h3>
        <p class="team-text">{{ data.content.eligibilityText || '尚无可核对的资格说明' }}</p>
        <p v-if="!eligible" role="status">
          当前不支持创建团队。{{ block }}
          <RouterLink :to="`/competitions/${id}`">返回赛事详情</RouterLink>
        </p>
        <form v-else class="team-form" @submit.prevent="submit">
          <p v-if="typed" role="status">
            {{
              resumed ? '已恢复未提交的输入' : '输入已暂存'
            }}，仅在本标签页内保留，刷新或退出后清空。尚未创建团队。
          </p>
          <fieldset :disabled="busy || conflict">
            <legend>团队资料（仅本人可见）</legend>
            <label for="team-name">团队名称</label
            ><input id="team-name" v-model="name" maxlength="100" required />
            <label for="team-goal">合作目标</label
            ><textarea id="team-goal" v-model="goal" maxlength="1000" rows="4" required />
            <label for="team-capacity"
              >目标容量（含队长，{{ data.content.minMembers }}～{{
                data.content.maxMembers
              }}人）</label
            ><input
              id="team-capacity"
              v-model.number="capacity"
              type="number"
              :min="data.content.minMembers ?? 1"
              :max="data.content.maxMembers ?? 100"
              step="1"
              required
            />
            <label for="team-deadline">招募截止时间（本机时区）</label
            ><input id="team-deadline" v-model="deadline" type="datetime-local" required />
            <p>不晚于报名截止；提交时服务器会重新检查。</p>
            <label class="team-confirm"
              ><input
                v-model="acknowledged"
                type="checkbox"
              />我已阅读资格原文，会向主办方确认；该声明不等于官方资格核验</label
            >
            <ElButton
              type="primary"
              native-type="submit"
              :loading="busy"
              :disabled="!acknowledged || conflict || !name.trim() || !goal.trim() || !deadline"
              >创建私有团队</ElButton
            >
          </fieldset>
          <p v-if="conflict" role="status">
            状态或资格占用已变化，请重新读取赛事并核对。已有团队可在“我的团队”查看。
          </p>
        </form>
        <RouterLink to="/account/teams" class="text-link">我的团队</RouterLink>
      </section></ReadState
    >
  </div>
</template>
