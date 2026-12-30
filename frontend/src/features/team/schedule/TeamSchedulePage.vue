<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { teamScheduleApi } from './api'
import {
  toForm,
  updateBody,
  copyUpdate,
  validateSchedule,
  type ScheduleForm,
  type ScheduleUpdate,
} from './model'
import { consistent, editable } from '../drafts/context'
import AvailabilityEditor from '../../user/matching-profile/AvailabilityEditor.vue'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { actionKeys } from '../../competition/moderation/actionKeys'
import { ApiError, errorMessage } from '../../../api/http'
import ReadState from '../../competition/moderation/ReadState.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import '../team.css'
import '../../../styles/matching-profile.css'
import './schedule.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const { session, data, loading, error, status, capture, current, reload, retry } = usePageRead(
  () => teamScheduleApi.context(id.value),
  { private: true, key: () => id.value },
)
const empty = (): ScheduleForm => ({ timeZone: '', availability: [] })
const form = ref(empty()),
  confirmed = ref(false),
  busy = ref(false),
  blocked = ref(false),
  saved = ref(false),
  feedback = ref(''),
  discard = ref(false)
const uncertain = ref<ScheduleUpdate | null>(null),
  keys = actionKeys()
const ready = computed(() => !!data.value && editable(data.value, id.value)),
  coherent = computed(() => !!data.value && consistent(data.value, id.value))
const dirty = computed(
  () =>
    !!data.value &&
    JSON.stringify({
      timeZone: form.value.timeZone || null,
      availability: form.value.availability,
    }) !== JSON.stringify(data.value.draft.schedule),
)
const issues = computed(() => validateSchedule(form.value))
const disabled = computed(
  () =>
    busy.value ||
    blocked.value ||
    saved.value ||
    loading.value ||
    !!error.value ||
    !!uncertain.value ||
    !ready.value,
)
watch(
  [id, () => session.user?.id, () => session.authGeneration],
  () => {
    form.value = empty()
    confirmed.value = busy.value = blocked.value = saved.value = discard.value = false
    feedback.value = ''
    uncertain.value = null
    keys.clear()
  },
  { flush: 'sync' },
)
watch(data, (value) => {
  if (value) {
    form.value = toForm(value.draft.schedule)
    confirmed.value = false
  }
})
watch(
  form,
  () => {
    confirmed.value = false
  },
  { deep: true, flush: 'sync' },
)
function hidePrivate() {
  data.value = null
  form.value = empty()
  uncertain.value = null
  confirmed.value = false
  keys.clear()
}
watch(status, (code) => {
  if ([401, 403, 404].includes(code)) hidePrivate()
})
async function readCurrent() {
  if (busy.value) return
  const snapshot = capture(),
    pending = uncertain.value
  discard.value = false
  feedback.value = ''
  confirmed.value = false
  await reload()
  if (!current(snapshot)) return
  if (!error.value) {
    if (data.value) form.value = toForm(data.value.draft.schedule)
    blocked.value = false
    uncertain.value = null
    keys.clear()
    if (pending)
      feedback.value =
        '已读取服务器状态。上次保存未取得回执，请按当前内容核对，不将重读当作保存成功。'
    else if (saved.value) feedback.value = '团队时间已保存。送审后才形成新的审核快照。'
    saved.value = false
  }
}
function requestReload() {
  if (dirty.value || uncertain.value) discard.value = true
  else void readCurrent()
}
async function save(replay = false) {
  if (
    !session.user ||
    !data.value ||
    busy.value ||
    loading.value ||
    blocked.value ||
    saved.value ||
    error.value
  )
    return
  if (
    replay
      ? !uncertain.value
      : !ready.value ||
        !confirmed.value ||
        !dirty.value ||
        !!uncertain.value ||
        !!issues.value.length
  )
    return
  const body = uncertain.value ?? updateBody(data.value.draft.teamVersion, form.value),
    snapshot = capture()
  busy.value = true
  feedback.value = ''
  try {
    await teamScheduleApi.save(
      id.value,
      body,
      keys.forRequest('team-schedule-save', id.value, body),
    )
    if (!current(snapshot)) return
    saved.value = true
    uncertain.value = null
    confirmed.value = false
    await reload()
    if (current(snapshot)) {
      feedback.value = error.value
        ? '保存回执已收到，但最新记录未能读取。请重新读取，不要再次保存。'
        : '团队时间已保存。送审后才形成新的审核快照。'
      if (!error.value) {
        if (data.value) form.value = toForm(data.value.draft.schedule)
        saved.value = false
      }
    }
  } catch (cause) {
    if (!current(snapshot)) return
    feedback.value = errorMessage(cause)
    confirmed.value = false
    const code = cause instanceof ApiError ? cause.status : 0
    if ([401, 403, 404].includes(code)) {
      status.value = code
      error.value = feedback.value
      hidePrivate()
    } else if (code === 409 || code === 429) {
      uncertain.value = null
      blocked.value = true
      feedback.value += ' 当前输入已保留，请重新读取后核对。'
    } else if (code === 0 || code >= 500) {
      uncertain.value = copyUpdate(body)
      feedback.value +=
        ' 保存结果尚未确认。仅可重试原正文和原操作键，或重新读取核对；不会自动重试。'
    }
  } finally {
    if (current(snapshot)) busy.value = false
  }
}
</script>
<template>
  <div class="page-container account-page moderation-page">
    <div class="breadcrumb">
      <RouterLink :to="`/account/teams/${id}`">团队详情</RouterLink><span>/</span
      ><span>团队可合作时间</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>团队可合作时间</h1>
        <p>当前队长声明的期望协作窗口，独立保存到私有草稿。</p>
      </div>
      <ElButton :disabled="busy || loading" @click="requestReload">重新读取团队时间</ElButton>
    </div>
    <FeedbackAlert
      :message="feedback"
      :type="feedback.startsWith('团队时间已保存') ? 'success' : saved ? 'warning' : 'error'"
    />
    <section v-if="discard" class="form-card team-content" role="alert">
      <p>重新读取会放弃本页未保存的时间和未确认保存正文。是否继续？</p>
      <ElButton :disabled="busy" @click="readCurrent">确认放弃并重新读取</ElButton
      ><ElButton @click="discard = false">保留本页时间</ElButton>
    </section>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.user ? requestReload() : retry()"
    >
      <section v-if="data" class="form-card team-content team-schedule-content">
        <p>团队：{{ data.team.name }} · 读取时团队版本 {{ data.draft.teamVersion }}</p>
        <p class="schedule-note">
          期望时段不代表成员已承诺，不会读取或复制个人的私有时间。空时段表示未知，不代表全天可用、不要求同步或时间满分。
        </p>
        <p class="schedule-note">
          与招募正文、目标偏好共用团队版本，另一表单保存后请重读。保存不公开、不自动送审；提交审核才冻结历史。岗位推荐使用已审时段和用户授权的时间资料。
        </p>
        <p v-if="!coherent" role="alert">两次读取的团队版本或状态不一致，请重新读取后再编辑。</p>
        <p v-else-if="!ready" role="status">
          当前团队、来源或截止不支持保存。待审时冻结，已审时请先返回团队详情明确开启招募修订。{{
            data.sourceError
          }}
        </p>
        <form class="team-form" @submit.prevent="save(false)">
          <fieldset class="schedule-fields" :disabled="disabled">
            <legend>期望协作窗口</legend>
            <label for="team-time-zone">团队时区</label
            ><input
              id="team-time-zone"
              v-model="form.timeZone"
              class="native-control"
              maxlength="64"
              placeholder="例如 Asia/Shanghai"
              aria-describedby="team-zone-help"
            />
            <p id="team-zone-help" class="field-help">
              请明确选择 IANA
              时区；不会默认采用电脑或个人资料的时区。所有星期、时间和有效日期按此时区理解，日期首尾均包含。
            </p>
            <AvailabilityEditor v-model="form.availability" :disabled="disabled" />
          </fieldset>
          <ul v-if="dirty && issues.length && !disabled" class="schedule-errors" role="alert">
            <li v-for="issue in issues" :key="issue">{{ issue }}</li>
          </ul>
          <p v-if="dirty" role="status">本页有未保存的时间。</p>
          <label class="team-confirm"
            ><input
              id="team-schedule-confirm"
              v-model="confirmed"
              type="checkbox"
              :disabled="disabled || !dirty || !!issues.length"
            />确认保存本次团队时间</label
          >
          <ElButton
            type="primary"
            native-type="submit"
            :loading="busy"
            :disabled="disabled || !dirty || !confirmed || !!issues.length"
            >保存团队时间</ElButton
          >
        </form>
        <div v-if="uncertain" class="schedule-retry">
          <p>输入已冻结，重试不会换正文或操作键。</p>
          <ElButton :disabled="busy || loading || blocked || !!error" @click="save(true)"
            >重试原保存</ElButton
          >
        </div>
        <nav class="schedule-links" aria-label="其他团队编辑">
          <RouterLink :to="`/account/teams/${id}/position-time`" class="text-link"
            >编辑岗位时间要求</RouterLink
          >
          <RouterLink :to="`/account/teams/${id}/recruitment`">招募正文与岗位</RouterLink
          ><RouterLink :to="`/account/teams/${id}/matching`">合作目标与偏好</RouterLink
          ><RouterLink :to="`/account/teams/${id}/submissions`">查看与提交招募审核</RouterLink>
        </nav>
      </section>
    </ReadState>
  </div>
</template>
