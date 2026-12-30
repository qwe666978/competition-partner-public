<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { teamMatchingApi, consistent, editable, type MatchingUpdate } from './api'
import { canonicalTags, isMatchingTags, type MatchingTags } from './tags'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { actionKeys } from '../../competition/moderation/actionKeys'
import { ApiError, errorMessage } from '../../../api/http'
import ReadState from '../../competition/moderation/ReadState.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import '../team.css'
import './matching-tags.css'

const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const { session, data, loading, error, status, capture, current, reload, retry } = usePageRead(
  () => teamMatchingApi.context(id.value),
  { private: true, key: () => id.value },
)
const empty = (): MatchingTags => ({ goals: [], cooperationPreferences: [] })
const form = ref(empty()),
  confirmed = ref(false),
  busy = ref(false),
  blocked = ref(false),
  saved = ref(false),
  feedback = ref(''),
  discard = ref(false)
const uncertain = ref<MatchingUpdate | null>(null),
  keys = actionKeys()
const ready = computed(() => !!data.value && editable(data.value, id.value))
const coherent = computed(() => !!data.value && consistent(data.value, id.value))
const dirty = computed(
  () =>
    !!data.value &&
    JSON.stringify(canonicalTags(form.value)) !==
      JSON.stringify(canonicalTags(data.value.draft.matching)),
)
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
    form.value = canonicalTags(value.draft.matching)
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
    if (data.value) form.value = canonicalTags(data.value.draft.matching)
    blocked.value = false
    uncertain.value = null
    keys.clear()
    if (pending)
      feedback.value =
        '已读取服务器状态。上次保存未取得回执，请按当前内容核对，不将重读当作保存成功。'
    else if (saved.value) feedback.value = '合作目标与偏好已保存。送审后才形成新的审核快照。'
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
      : !ready.value || !confirmed.value || !dirty.value || !!uncertain.value
  )
    return
  if (!isMatchingTags(form.value)) {
    feedback.value = '请选择有效且不重复的目标与偏好。'
    return
  }
  const body = uncertain.value ?? {
    expectedVersion: data.value.draft.teamVersion,
    ...canonicalTags(form.value),
  }
  const snapshot = capture()
  busy.value = true
  feedback.value = ''
  try {
    await teamMatchingApi.save(
      id.value,
      body,
      keys.forRequest('team-matching-save', id.value, body),
    )
    if (!current(snapshot)) return
    saved.value = true
    uncertain.value = null
    confirmed.value = false
    await reload()
    if (current(snapshot)) {
      feedback.value = error.value
        ? '保存回执已收到，但最新记录未能读取。请重新读取，不要再次保存。'
        : '合作目标与偏好已保存。送审后才形成新的审核快照。'
      if (!error.value) {
        if (data.value) form.value = canonicalTags(data.value.draft.matching)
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
      uncertain.value = { ...body, ...canonicalTags(body) }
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
      ><span>合作目标与偏好</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>团队合作目标与偏好</h1>
        <p>由当前队长明确选择，独立保存到私有草稿。</p>
      </div>
      <ElButton :disabled="busy || loading" @click="requestReload">重新读取目标与偏好</ElButton>
    </div>
    <FeedbackAlert
      :message="feedback"
      :type="feedback.startsWith('合作目标与偏好已保存') ? 'success' : saved ? 'warning' : 'error'"
    />
    <section v-if="discard" class="form-card team-content" role="alert">
      <p>重新读取会放弃本页未保存的选择和未确认保存正文。是否继续？</p>
      <ElButton :disabled="busy" @click="readCurrent">确认放弃并重新读取</ElButton
      ><ElButton @click="discard = false">保留本页选择</ElButton>
    </section>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.user ? requestReload() : retry()"
    >
      <section v-if="data" class="form-card team-content matching-tags-content">
        <p>团队：{{ data.team.name }} · 读取时团队版本 {{ data.draft.teamVersion }}</p>
        <p class="matching-tags-note">
          这里是明确选项，原招募文字不变。空列表表示未填写或未知，不代表完全一致。当前没有推荐分数或自动组队。
        </p>
        <p class="matching-tags-note">
          此表单与招募正文共用团队版本；另一个表单保存后，请先重读。保存不公开、不自动提交审核；送审时会冻结这些选择，旧快照保持不变。
        </p>
        <p v-if="!coherent" role="alert">两次读取的团队版本或状态不一致，请重新读取后再编辑。</p>
        <p v-else-if="!ready" role="status">
          当前团队、来源或截止不支持保存。待审时冻结，已审时请先返回团队详情明确开启招募修订。{{
            data.sourceError
          }}
        </p>
        <form class="team-form matching-tags-form" @submit.prevent="save(false)">
          <fieldset :disabled="disabled">
            <legend>结构化合作目标</legend>
            <label v-for="option in data.goals" :key="option.code"
              ><input v-model="form.goals" type="checkbox" :value="option.code" />{{
                option.label
              }}</label
            >
            <p v-if="!form.goals.length">未选择目标，保存后按未知处理。</p>
          </fieldset>
          <fieldset :disabled="disabled">
            <legend>结构化合作偏好</legend>
            <label v-for="option in data.preferences" :key="option.code"
              ><input
                v-model="form.cooperationPreferences"
                type="checkbox"
                :value="option.code"
              />{{ option.label }}</label
            >
            <p v-if="!form.cooperationPreferences.length">未选择偏好，保存后按未知处理。</p>
          </fieldset>
          <p v-if="dirty" role="status">本页有未保存的选择。</p>
          <label class="team-confirm"
            ><input
              v-model="confirmed"
              type="checkbox"
              :disabled="disabled || !dirty"
            />确认保存本次团队目标与偏好</label
          >
          <ElButton
            type="primary"
            native-type="submit"
            :loading="busy"
            :disabled="disabled || !dirty || !confirmed"
            >保存合作目标与偏好</ElButton
          >
        </form>
        <div v-if="uncertain" class="matching-tags-retry">
          <p>输入已冻结，重试不会换正文或操作键。</p>
          <ElButton :disabled="busy || loading || blocked || !!error" @click="save(true)"
            >重试原保存</ElButton
          >
        </div>
        <div class="matching-tags-links">
          <RouterLink :to="`/account/teams/${id}/schedule`" class="text-link"
            >编辑团队可合作时间</RouterLink
          >
          <RouterLink :to="`/account/teams/${id}/recruitment`" class="text-link"
            >返回招募正文与岗位编辑</RouterLink
          ><RouterLink :to="`/account/teams/${id}/submissions`" class="text-link"
            >查看与提交招募审核</RouterLink
          >
        </div>
      </section>
    </ReadState>
  </div>
</template>
