<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { positionSportApi } from './api'
import SportPositionPicker from './SportPositionPicker.vue'
import { updateBody, modes, type PositionSportUpdate } from './model'
import { consistent, editable } from '../drafts/context'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { actionKeys } from '../../competition/moderation/actionKeys'
import { ApiError, errorMessage } from '../../../api/http'
import ReadState from '../../competition/moderation/ReadState.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import '../team.css'
import './position-sport.css'
import '../../user/personal-sport/personal-sport.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? '')),
  code = computed(() => String(route.params.code ?? ''))
const { session, data, loading, error, status, capture, current, reload, retry } = usePageRead(
  () => positionSportApi.context(id.value, code.value),
  { private: true, key: () => `${id.value}/${code.value}` },
)
const mode = ref<'UNKNOWN' | 'ANY' | 'SELECTED'>('UNKNOWN'),
  ids = ref<string[]>([]),
  hard = ref(false),
  confirmed = ref(false),
  busy = ref(false),
  blocked = ref(false),
  saved = ref(false),
  feedback = ref(''),
  discard = ref(false),
  uncertain = ref<PositionSportUpdate | null>(null),
  keys = actionKeys()
const sportsDomain = computed(() => data.value?.source?.content.categoryCode === 'SPORTS')
const coherent = computed(() => !!data.value && consistent(data.value, id.value))
const ready = computed(
  () =>
    !!data.value &&
    editable(data.value, id.value) &&
    data.value.parentVersion === data.value.draft.teamVersion &&
    data.value.draft.teamVersion < Number.MAX_SAFE_INTEGER,
)
const known = computed(() => data.value?.draft.sportPositionRequirement.positions ?? [])
const unavailable = computed(() => known.value.filter((p) => !p.enabled).map((p) => p.id))
const dirty = computed(() => {
  const r = data.value?.draft.sportPositionRequirement
  return (
    !!r &&
    (mode.value !== r.mode ||
      hard.value !== r.hardRequired ||
      [...ids.value].sort().join(',') !==
        r.positions
          .map((p) => p.id)
          .sort()
          .join(','))
  )
})
const valid = computed(() => {
  try {
    updateBody(data.value?.draft.teamVersion ?? 0, mode.value, hard.value, ids.value)
  } catch {
    return false
  }
  return (
    mode.value === 'UNKNOWN' ||
    (!!sportsDomain.value &&
      !!data.value?.draft.draftEnabled &&
      !!data.value?.parentSport?.enabled &&
      (mode.value !== 'SELECTED' || !ids.value.some((id) => unavailable.value.includes(id))))
  )
})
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
  [id, code, () => session.user?.id, () => session.authGeneration],
  () => {
    data.value = null
    mode.value = 'UNKNOWN'
    ids.value = []
    hard.value = false
    confirmed.value = busy.value = blocked.value = saved.value = discard.value = false
    feedback.value = ''
    uncertain.value = null
    keys.clear()
  },
  { flush: 'sync' },
)
watch(data, (v) => {
  if (v) {
    mode.value = v.draft.sportPositionRequirement.mode
    hard.value = v.draft.sportPositionRequirement.hardRequired
    ids.value = v.draft.sportPositionRequirement.positions.map((p) => p.id)
    confirmed.value = false
  }
})
watch(
  [mode, hard, ids],
  () => {
    confirmed.value = false
  },
  { flush: 'sync', deep: true },
)
function hidePrivate() {
  data.value = null
  ids.value = []
  hard.value = false
  uncertain.value = null
  confirmed.value = false
  keys.clear()
}
watch(status, (code) => {
  if ([401, 403, 404].includes(code)) hidePrivate()
})
function chooseMode(event: Event) {
  const target = event.target
  if (
    !target ||
    !('value' in target) ||
    !['UNKNOWN', 'ANY', 'SELECTED'].includes(String(target.value))
  )
    return
  mode.value = String(target.value) as typeof mode.value
  ids.value = []
  hard.value = false
}
async function readCurrent() {
  if (busy.value) return
  const snapshot = capture()
  discard.value = false
  feedback.value = ''
  confirmed.value = false
  await reload()
  if (!current(snapshot)) return
  if (!error.value) {
    if (data.value) {
      mode.value = data.value.draft.sportPositionRequirement.mode
      hard.value = data.value.draft.sportPositionRequirement.hardRequired
      ids.value = data.value.draft.sportPositionRequirement.positions.map((p) => p.id)
    }
    blocked.value = false
    uncertain.value = null
    saved.value = false
    keys.clear()
    feedback.value = '已读取当前团队状态，请核对后重新选择；重读不等于恢复上次保存回执。'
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
      : !ready.value || !confirmed.value || !dirty.value || !!uncertain.value || !valid.value
  )
    return
  const body =
      uncertain.value ??
      updateBody(data.value.draft.teamVersion, mode.value, hard.value, ids.value),
    snapshot = capture()
  busy.value = true
  feedback.value = ''
  try {
    await positionSportApi.save(
      id.value,
      code.value,
      body,
      keys.forRequest('position-sport-save', `${id.value}/${code.value}`, body),
    )
    if (!current(snapshot)) return
    saved.value = true
    uncertain.value = null
    confirmed.value = false
    await reload()
    if (current(snapshot)) {
      feedback.value = error.value
        ? '保存回执已收到，但最新团队未能读取，请重读，不要再次保存。'
        : '岗位运动位置已保存。送审后才冻结新快照。'
      if (!error.value) saved.value = false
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
      feedback.value += ' 当前选择已保留，请重新读取后核对。'
    } else if (code === 0 || code >= 500) {
      uncertain.value = { ...body, sportPositionIds: [...body.sportPositionIds] }
      feedback.value += ' 保存结果尚未确认，仅可恢复原请求回执或重读；不会自动重试。'
    }
  } finally {
    if (current(snapshot)) busy.value = false
  }
}
</script>
<template>
  <div class="page-container account-page position-sport-page">
    <div class="breadcrumb">
      <RouterLink :to="`/account/teams/${id}/position-sport`">岗位运动位置</RouterLink><span>/</span
      ><span>{{ code }}</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>岗位运动位置</h1>
        <p>保存到私有工作稿，送审时冻结要求。</p>
      </div>
      <ElButton :disabled="busy || loading" @click="requestReload">重新读取岗位位置</ElButton>
    </div>
    <FeedbackAlert
      :message="feedback"
      :type="feedback.startsWith('岗位运动位置已保存') ? 'success' : 'warning'"
    />
    <section v-if="discard" class="form-card" role="alert">
      <p>重新读取会放弃未保存选择和未确认请求，是否继续？</p>
      <ElButton @click="readCurrent">确认放弃并重新读取</ElButton
      ><ElButton @click="discard = false">保留本页选择</ElButton>
    </section>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.user ? requestReload() : retry()"
    >
      <section v-if="data" class="form-card team-content">
        <h2>{{ data.draft.title }}</h2>
        <p>读取时团队版本 {{ data.draft.teamVersion }} · {{ data.draft.reviewStatus }}</p>
        <p>
          团队运动项目：{{ data.parentSport?.name ?? '未填写'
          }}<strong v-if="data.parentSport?.enabled === false">（已停用）</strong>
        </p>
        <p>
          已保存：{{ modes[data.draft.sportPositionRequirement.mode]
          }}<template v-for="p in known" :key="p.id">
            · {{ p.name }}{{ p.enabled ? '' : '（已停用）' }}</template
          >
        </p>
        <p v-if="!coherent || data.parentVersion !== data.draft.teamVersion" role="alert">
          读取版本不一致，请重新读取后核对。
        </p>
        <p v-if="!ready" role="status">
          当前状态不支持此保存。请核对项目、来源、截止、岗位及审核状态；待审须先撤回，已审须先开启修订。{{
            data.sourceError
          }}
        </p>
        <p v-if="!data.draft.draftEnabled">此岗位已从工作稿省略，仅可清空要求。</p>
        <form class="team-form" @submit.prevent="save(false)">
          <fieldset :disabled="disabled">
            <legend>本次位置要求</legend>
            <label for="position-sport-mode">声明方式</label>
            <select id="position-sport-mode" :value="mode" @change="chooseMode">
              <option value="UNKNOWN">未填写</option>
              <option
                value="ANY"
                :disabled="!sportsDomain || !data.draft.draftEnabled || !data.parentSport?.enabled"
              >
                不限位置
              </option>
              <option
                value="SELECTED"
                :disabled="!sportsDomain || !data.draft.draftEnabled || !data.parentSport?.enabled"
              >
                接受指定位置
              </option>
            </select>
            <SportPositionPicker
              v-if="mode === 'SELECTED' && data.parentSport"
              :key="`${id}/${code}/${session.authGeneration}/${session.user?.id}/${data.parentSport.id}`"
              v-model="ids"
              :sport="data.parentSport.id"
              :known="known"
              :unavailable="unavailable"
              :disabled="disabled"
            />
            <label v-if="mode === 'SELECTED'" class="sport-check"
              ><input
                id="position-sport-hard"
                v-model="hard"
                type="checkbox"
              />声明为匹配必需（用于推荐筛选，不限制申请）</label
            >
            <p>指定1～5项，满足任一即可；未填写不代表不限位置。位置要求不证明能力或官方资格。</p>
            <label class="sport-check"
              ><input
                id="position-sport-confirm"
                v-model="confirmed"
                type="checkbox"
                :disabled="!dirty || !valid"
              />确认保存本次岗位位置要求</label
            >
          </fieldset>
          <ElButton
            type="primary"
            native-type="submit"
            :disabled="disabled || !confirmed || !dirty || !valid"
            :loading="busy"
            >保存岗位位置</ElButton
          >
        </form>
        <div v-if="uncertain" role="alert">
          <p>原请求已固定，仅恢复回执，不覆盖之后的新状态。</p>
          <ElButton :disabled="busy || loading" @click="save(true)">恢复原请求回执</ElButton>
        </div>
        <p>
          更换或清空团队项目须先清空所有未退役岗位的位置要求。保存不公开或自动送审，不改变当前申请或入队规则。
        </p>
      </section>
    </ReadState>
  </div>
</template>
