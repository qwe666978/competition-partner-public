<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { positionExperienceApi } from './api'
import {
  experienceLabels,
  experienceHelp,
  toForm,
  updateBody,
  copyUpdate,
  validateForm,
  type PositionExperienceForm,
  type PositionExperienceUpdate,
} from './model'
import { consistent, editable } from '../drafts/context'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { actionKeys } from '../../competition/moderation/actionKeys'
import { ApiError, errorMessage } from '../../../api/http'
import ReadState from '../../competition/moderation/ReadState.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import '../team.css'
import '../position-cooperation/position-cooperation.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const { session, data, loading, error, status, capture, current, reload, retry } = usePageRead(
  () => positionExperienceApi.context(id.value),
  { private: true, key: () => id.value },
)
const empty = (): PositionExperienceForm[] => []
const form = ref(empty()),
  confirmed = ref(false),
  busy = ref(false),
  blocked = ref(false),
  saved = ref(false),
  feedback = ref(''),
  discard = ref(false)
const uncertain = ref<PositionExperienceUpdate | null>(null),
  keys = actionKeys()
const ready = computed(
    () =>
      !!data.value &&
      editable(data.value, id.value) &&
      data.value.draft.positions.length > 0 &&
      data.value.draft.teamVersion < Number.MAX_SAFE_INTEGER &&
      ['ACADEMIC', 'TECHNOLOGY', 'ENTREPRENEURSHIP', 'ARTS'].includes(
        data.value.source?.content.categoryCode ?? '',
      ),
  ),
  coherent = computed(() => !!data.value && consistent(data.value, id.value))
const dirty = computed(
  () =>
    !!data.value &&
    JSON.stringify(form.value) !== JSON.stringify(toForm(data.value.draft.positions)),
)
const issues = computed(() => validateForm(form.value))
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
    form.value = toForm(value.draft.positions)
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
    if (data.value) form.value = toForm(data.value.draft.positions)
    blocked.value = false
    uncertain.value = null
    keys.clear()
    if (pending)
      feedback.value =
        '已读取服务器状态。上次保存未取得回执，请按当前内容核对，不将重读当作保存成功。'
    else if (saved.value) feedback.value = '岗位经验期望已保存。送审后才形成新的审核快照。'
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
    await positionExperienceApi.save(
      id.value,
      body,
      keys.forRequest('position-experience-save', id.value, body),
    )
    if (!current(snapshot)) return
    saved.value = true
    uncertain.value = null
    confirmed.value = false
    await reload()
    if (current(snapshot)) {
      feedback.value = error.value
        ? '保存回执已收到，但最新记录未能读取。请重新读取，不要再次保存。'
        : '岗位经验期望已保存。送审后才形成新的审核快照。'
      if (!error.value) {
        if (data.value) form.value = toForm(data.value.draft.positions)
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
      ><span>岗位经验期望</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>岗位经验期望</h1>
        <p>当前队长为启用岗位声明经验期望，保存到私有草稿。</p>
      </div>
      <ElButton :disabled="busy || loading" @click="requestReload">重新读取岗位经验期望</ElButton>
    </div>
    <FeedbackAlert
      :message="feedback"
      :type="feedback.startsWith('岗位经验期望已保存') ? 'success' : saved ? 'warning' : 'error'"
    />
    <section v-if="discard" class="form-card team-content" role="alert">
      <p>重新读取会放弃本页未保存的要求和未确认保存正文。是否继续？</p>
      <ElButton :disabled="busy" @click="readCurrent">确认放弃并重新读取</ElButton
      ><ElButton @click="discard = false">保留本页要求</ElButton>
    </section>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.user ? requestReload() : retry()"
    >
      <section v-if="data" class="form-card team-content position-cooperation-content">
        <p>团队：{{ data.team.name }} · 读取时团队版本 {{ data.draft.teamVersion }}</p>
        <p class="position-cooperation-note">
          这些是岗位要求，不代表成员承诺。推荐时按授权核对同领域经历数，不向队长公开私人履历，也不改变申请、邀请或入队规则。
        </p>
        <p class="position-cooperation-note">
          与招募正文、目标偏好和团队时段共用版本。保存不会公开或自动送审；提交审核才冻结历史。不会从旧说明推断次数，不按学校或奖项等级加分。
        </p>
        <p v-if="!coherent" role="alert">两次读取的团队版本或状态不一致，请重新读取后再编辑。</p>
        <p v-else-if="!data.draft.positions.length" role="status">
          尚无启用岗位，请先在招募正文中配置岗位，再重新读取。
        </p>
        <p v-else-if="!ready" role="status">
          当前团队、来源或截止不支持保存。待审时冻结，已审时请返回团队详情明确开启招募修订。{{
            data.sourceError
          }}
        </p>
        <form v-if="form.length" class="team-form" @submit.prevent="save(false)">
          <fieldset
            v-for="(row, index) in form"
            :key="row.positionId"
            class="position-cooperation-role"
            :disabled="disabled"
          >
            <legend>{{ row.title }} · {{ row.positionCode }}</legend>
            <label :for="`experience-mode-${index}`" class="position-cooperation-label">
              经验期望
              <select
                :id="`experience-mode-${index}`"
                v-model="row.experienceRequirement.mode"
                @change="
                  row.experienceRequirement.mode !== 'EXPECTED' &&
                  (row.experienceRequirement.expectedCount = null)
                "
                class="native-control"
                :aria-describedby="`experience-help-${index}`"
              >
                <option v-for="(label, mode) in experienceLabels" :key="mode" :value="mode">
                  {{ label }}
                </option>
              </select>
            </label>
            <p :id="`experience-help-${index}`" class="field-help">
              {{ experienceHelp[row.experienceRequirement.mode] }}
            </p>
            <label
              v-if="row.experienceRequirement.mode === 'EXPECTED'"
              :for="`experience-count-${index}`"
              class="position-cooperation-label"
              >期望同领域经历数（1～20次）<input
                :id="`experience-count-${index}`"
                v-model.number="row.experienceRequirement.expectedCount"
                class="native-control"
                type="number"
                min="1"
                max="20"
                step="1"
                inputmode="numeric"
            /></label>
          </fieldset>
          <ul
            v-if="dirty && issues.length && !disabled"
            class="position-cooperation-errors"
            role="alert"
          >
            <li v-for="issue in issues" :key="issue">{{ issue }}</li>
          </ul>
          <p v-if="dirty" role="status">本页有未保存的岗位经验期望。</p>
          <label class="team-confirm"
            ><input
              id="position-experience-confirm"
              v-model="confirmed"
              type="checkbox"
              :disabled="disabled || !dirty || !!issues.length"
            />确认保存本次岗位经验期望</label
          >
          <ElButton
            type="primary"
            native-type="submit"
            :loading="busy"
            :disabled="disabled || !dirty || !confirmed || !!issues.length"
            >保存岗位经验期望</ElButton
          >
        </form>
        <div v-if="uncertain">
          <p>输入已冻结，重试不会换正文或操作键。</p>
          <ElButton :disabled="busy || loading || blocked || !!error" @click="save(true)"
            >重试原保存</ElButton
          >
        </div>
        <nav class="position-cooperation-links" aria-label="其他团队编辑">
          <RouterLink :to="`/account/teams/${id}/recruitment`">招募正文与岗位</RouterLink
          ><RouterLink :to="`/account/teams/${id}/position-time`">岗位时间要求</RouterLink
          ><RouterLink :to="`/account/teams/${id}/submissions`">查看与提交招募审核</RouterLink>
        </nav>
      </section>
    </ReadState>
  </div>
</template>
