<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { positionLevelApi } from './api'
import { empty, choiceOf, type Choice, type Scale } from './model'
import type { Available } from './api'
import { onBeforeUnmount } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import { updateBody, modes, type Update } from './model'
import { consistent, editable } from '../drafts/context'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { actionKeys } from '../../competition/moderation/actionKeys'
import { ApiError, errorMessage } from '../../../api/http'
import ReadState from '../../competition/moderation/ReadState.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import '../team.css'
import './position-sport-level.css'
import '../../user/personal-sport/personal-sport.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? '')),
  code = computed(() => String(route.params.code ?? ''))
const { session, data, loading, error, status, capture, current, reload, retry } = usePageRead(
  () => positionLevelApi.context(id.value, code.value),
  { private: true, key: () => `${id.value}/${code.value}` },
)
const mode = ref<'UNKNOWN' | 'ANY' | 'RANGE'>('UNKNOWN'),
  choice = ref<Choice>(empty()),
  available = ref<Available | null>(null),
  catalogBusy = ref(false),
  catalogError = ref(''),
  catalogLoaded = ref(false),
  hard = ref(false),
  confirmed = ref(false),
  busy = ref(false),
  blocked = ref(false),
  saved = ref(false),
  feedback = ref(''),
  discard = ref(false),
  uncertain = ref<Update | null>(null),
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
const known = computed(() => data.value?.draft.sportLevelRequirement.selection ?? null)
const levels = computed(() => {
  if (available.value?.scale?.id === choice.value.scaleId) return available.value.scale.levels
  const saved = known.value
  if (!saved || saved.scaleId !== choice.value.scaleId) return []
  return [
    ...new Map(
      [saved.minimum, saved.maximum, ...(saved.target ? [saved.target] : [])].map((l) => [
        l.index,
        l,
      ]),
    ).values(),
  ].sort((a, b) => a.index - b.index)
})
const dirty = computed(() => {
  const r = data.value?.draft.sportLevelRequirement
  return (
    !!r &&
    (mode.value !== r.mode ||
      hard.value !== r.hardRequired ||
      JSON.stringify(choice.value) !== JSON.stringify(choiceOf(r)))
  )
})
const valid = computed(() => {
  try {
    updateBody(data.value?.draft.teamVersion ?? 0, mode.value, hard.value, choice.value)
  } catch {
    return false
  }
  return (
    mode.value === 'UNKNOWN' ||
    (!!sportsDomain.value &&
      !!data.value?.draft.draftEnabled &&
      !!data.value?.parentSport?.enabled &&
      (mode.value !== 'RANGE' ||
        available.value?.scale?.id === choice.value.scaleId ||
        (known.value?.scaleId === choice.value.scaleId && known.value.scaleEnabled)))
  )
})
const disabled = computed(
  () =>
    busy.value ||
    catalogBusy.value ||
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
    choice.value = empty()
    available.value = null
    catalogLoaded.value = false
    catalogError.value = ''
    catalogBusy.value = false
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
    mode.value = v.draft.sportLevelRequirement.mode
    hard.value = v.draft.sportLevelRequirement.hardRequired
    choice.value = choiceOf(v.draft.sportLevelRequirement)
    available.value = null
    catalogLoaded.value = false
    catalogError.value = ''
    confirmed.value = false
  }
})
watch(
  [mode, hard, choice],
  () => {
    confirmed.value = false
  },
  { flush: 'sync', deep: true },
)
function hidePrivate() {
  data.value = null
  choice.value = empty()
  available.value = null
  catalogLoaded.value = false
  catalogError.value = ''
  catalogBusy.value = false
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
    !['UNKNOWN', 'ANY', 'RANGE'].includes(String(target.value))
  )
    return
  mode.value = String(target.value) as typeof mode.value
  choice.value = empty()
  available.value = null
  catalogLoaded.value = false
  catalogError.value = ''
  catalogBusy.value = false
  hard.value = false
}
async function readCurrent() {
  if (busy.value || catalogBusy.value) return
  const snapshot = capture()
  discard.value = false
  feedback.value = ''
  confirmed.value = false
  await reload()
  if (!current(snapshot)) return
  if (!error.value) {
    if (data.value) {
      mode.value = data.value.draft.sportLevelRequirement.mode
      hard.value = data.value.draft.sportLevelRequirement.hardRequired
      choice.value = choiceOf(data.value.draft.sportLevelRequirement)
      available.value = null
      catalogLoaded.value = false
      catalogError.value = ''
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
    catalogBusy.value ||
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
      updateBody(data.value.draft.teamVersion, mode.value, hard.value, choice.value),
    snapshot = capture()
  busy.value = true
  feedback.value = ''
  try {
    await positionLevelApi.save(
      id.value,
      code.value,
      body,
      keys.forRequest('position-sport-level-save', `${id.value}/${code.value}`, body),
    )
    if (!current(snapshot)) return
    saved.value = true
    uncertain.value = null
    confirmed.value = false
    await reload()
    if (current(snapshot)) {
      feedback.value = error.value
        ? '保存回执已收到，但最新团队未能读取，请重读，不要再次保存。'
        : '岗位体育水平已保存。送审后才冻结新快照。'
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
      uncertain.value = { ...body, scaleId: body.scaleId }
      feedback.value += ' 保存结果尚未确认，仅可恢复原请求回执或重读；不会自动重试。'
    }
  } finally {
    if (current(snapshot)) busy.value = false
  }
}
async function readScale() {
  if (disabled.value || !data.value || mode.value !== 'RANGE') return
  const snap = capture()
  catalogBusy.value = true
  catalogError.value = ''
  catalogLoaded.value = false
  available.value = null
  try {
    const r = await positionLevelApi.available(id.value, code.value)
    if (!current(snap)) return
    if (
      r.teamVersion !== data.value.draft.teamVersion ||
      r.positionId !== data.value.draft.positionId ||
      r.sportId !== data.value.parentSport?.id
    ) {
      blocked.value = true
      catalogError.value = '量表和团队版本不一致，请重新读取岗位水平。'
      return
    }
    available.value = r
    catalogLoaded.value = true
  } catch (e) {
    if (!current(snap)) return
    catalogError.value = errorMessage(e)
    const state = e instanceof ApiError ? e.status : 0
    if ([401, 403, 404].includes(state)) {
      status.value = state
      error.value = catalogError.value
      hidePrivate()
    } else if ([409, 429].includes(state)) blocked.value = true
  } finally {
    if (current(snap)) catalogBusy.value = false
  }
}
function adoptScale(scale: Scale) {
  if (disabled.value || available.value?.scale?.id !== scale.id) return
  choice.value = { ...empty(), scaleId: scale.id }
}
function unload(event: Event) {
  if (busy.value || catalogBusy.value || dirty.value || uncertain.value) {
    event.preventDefault()
    Object.assign(event, { returnValue: '' })
  }
}
globalThis.addEventListener('beforeunload', unload)
onBeforeUnmount(() => globalThis.removeEventListener('beforeunload', unload))
onBeforeRouteLeave(() => {
  if (busy.value || catalogBusy.value) return false
  return (
    (!dirty.value && !uncertain.value) ||
    globalThis.confirm('离开会放弃未保存的岗位水平选择或未确认请求，是否继续？')
  )
})
</script>
<template>
  <div class="page-container account-page position-sport-level-page">
    <div class="breadcrumb">
      <RouterLink :to="`/account/teams/${id}/position-sport-level`">岗位体育水平</RouterLink
      ><span>/</span><span>{{ code }}</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>岗位体育水平</h1>
        <p>保存到私有工作稿，送审时冻结要求。</p>
      </div>
      <ElButton :disabled="busy || loading || catalogBusy" @click="requestReload"
        >重新读取岗位水平</ElButton
      >
    </div>
    <FeedbackAlert
      :message="feedback"
      :type="feedback.startsWith('岗位体育水平已保存') ? 'success' : 'warning'"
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
        <p>已保存：{{ modes[data.draft.sportLevelRequirement.mode] }}</p>
        <p v-if="known">
          {{ known.scaleName }} · {{ known.minimum.name }} 至 {{ known.maximum.name }}（含两端） ·
          目标：{{ known.target?.name ?? '未设置' }}
          <strong v-if="!known.scaleEnabled">（量表已停用）</strong>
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
            <legend>本次水平要求</legend>
            <label for="position-sport-level-mode">声明方式</label>
            <select id="position-sport-level-mode" :value="mode" @change="chooseMode">
              <option value="UNKNOWN">未填写</option>
              <option
                value="ANY"
                :disabled="!sportsDomain || !data.draft.draftEnabled || !data.parentSport?.enabled"
              >
                不限水平
              </option>
              <option
                value="RANGE"
                :disabled="!sportsDomain || !data.draft.draftEnabled || !data.parentSport?.enabled"
              >
                指定水平区间
              </option>
            </select>
            <template v-if="mode === 'RANGE'">
              <p>读取可选量表不会自动换绑已保存要求。请核对量表后明确采用，再设置区间。</p>
              <ElButton :disabled="disabled" @click="readScale">读取当前可用量表</ElButton>
              <p v-if="catalogBusy" role="status">正在读取可用量表…</p>
              <p v-if="catalogError" role="alert">{{ catalogError }}</p>
              <p v-if="catalogLoaded && !available?.scale" role="status">
                当前没有启用量表，请联系管理员维护；这不代表不限水平。
              </p>
              <div v-if="available?.scale">
                <p>已读取量表：{{ available.scale.name }}（{{ available.scale.code }}）</p>
                <ElButton :disabled="disabled" @click="adoptScale(available.scale)"
                  >采用已读取量表</ElButton
                >
              </div>
              <p>
                本次量表：{{
                  choice.scaleId
                    ? available?.scale?.id === choice.scaleId
                      ? available.scale.name
                      : known?.scaleName
                    : '尚未选择'
                }}
              </p>
              <label for="position-sport-level-min">最低等级（包含）</label>
              <select
                id="position-sport-level-min"
                v-model="choice.minimumIndex"
                :disabled="!choice.scaleId"
              >
                <option :value="null">请选择最低等级</option>
                <option v-for="l in levels" :key="l.index" :value="l.index">{{ l.name }}</option>
              </select>
              <label for="position-sport-level-max">最高等级（包含）</label>
              <select
                id="position-sport-level-max"
                v-model="choice.maximumIndex"
                :disabled="!choice.scaleId"
              >
                <option :value="null">请选择最高等级</option>
                <option v-for="l in levels" :key="l.index" :value="l.index">{{ l.name }}</option>
              </select>
              <label for="position-sport-level-target">期望目标（可选）</label>
              <select
                id="position-sport-level-target"
                v-model="choice.targetIndex"
                :disabled="!choice.scaleId"
              >
                <option :value="null">不设置目标</option>
                <option v-for="l in levels" :key="l.index" :value="l.index">{{ l.name }}</option>
              </select>
              <label class="sport-check"
                ><input
                  id="position-sport-level-hard"
                  v-model="hard"
                  type="checkbox"
                />声明为匹配必需（用于推荐筛选，不限制申请）</label
              >
              <p v-if="!valid" role="alert">
                请核对可用量表和区间：最低不高于最高，目标须在区间内；未填写不能当作第一个等级。
              </p>
            </template>
            <p>
              等级来自同一份量表，区间含两端；未填写不代表不限水平，也不证明个人能力或官方资格。
            </p>
            <label class="sport-check"
              ><input
                id="position-sport-level-confirm"
                v-model="confirmed"
                type="checkbox"
                :disabled="!dirty || !valid"
              />确认保存本次岗位水平要求</label
            >
          </fieldset>
          <ElButton
            type="primary"
            native-type="submit"
            :disabled="disabled || !confirmed || !dirty || !valid"
            :loading="busy"
            >保存岗位水平</ElButton
          >
        </form>
        <div v-if="uncertain" role="alert">
          <p>原请求已固定，仅恢复回执，不覆盖之后的新状态。</p>
          <ElButton :disabled="busy || loading" @click="save(true)">恢复原请求回执</ElButton>
        </div>
        <p>
          更换或清空团队项目须先清空所有未退役岗位的水平要求。保存不公开或自动送审，不改变当前申请或入队规则。
        </p>
      </section>
    </ReadState>
  </div>
</template>
