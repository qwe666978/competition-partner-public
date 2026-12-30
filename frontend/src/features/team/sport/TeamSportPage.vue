<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { teamSportApi } from './api'
import { updateBody, type SportUpdate, type SportItem } from './model'
// Only the bounded public dictionary is used; no personal profile endpoint is called.
import { sportSettingsApi } from '../../user/personal-sport/api'
import { consistent, editable } from '../drafts/context'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { actionKeys } from '../../competition/moderation/actionKeys'
import { ApiError, errorMessage } from '../../../api/http'
import ReadState from '../../competition/moderation/ReadState.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import '../team.css'
import '../../user/personal-sport/personal-sport.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const { session, data, loading, error, status, capture, current, reload, retry } = usePageRead(
  () => teamSportApi.context(id.value),
  { private: true, key: () => id.value },
)
const mode = ref<'UNKNOWN' | 'SELECTED'>('UNKNOWN'),
  sportId = ref<string | null>(null),
  confirmed = ref(false),
  busy = ref(false),
  blocked = ref(false),
  saved = ref(false),
  feedback = ref(''),
  discard = ref(false),
  uncertain = ref<SportUpdate | null>(null),
  keys = actionKeys()
const page = ref(1),
  keyword = ref(''),
  search = ref(''),
  known = ref<Record<string, SportItem>>({})
const catalog = usePageRead(() => sportSettingsApi.catalog(page.value, keyword.value), {
  private: true,
  key: () => `${id.value}/${page.value}/${keyword.value}`,
})
const catalogData = catalog.data,
  catalogLoading = catalog.loading,
  catalogError = catalog.error,
  catalogStatus = catalog.status
const selected = computed(() => (sportId.value ? known.value[sportId.value] : null))
const sportsDomain = computed(() => data.value?.source?.content.categoryCode === 'SPORTS')
const coherent = computed(() => !!data.value && consistent(data.value, id.value))
const ready = computed(
  () =>
    !!data.value &&
    editable(data.value, id.value) &&
    data.value.draft.teamVersion < Number.MAX_SAFE_INTEGER &&
    (sportsDomain.value || mode.value === 'UNKNOWN'),
)
const dirty = computed(
  () =>
    !!data.value &&
    (data.value.draft.sportRequirement.mode !== mode.value ||
      (data.value.draft.sportRequirement.sport?.id ?? null) !== sportId.value),
)
const valid = computed(() =>
  mode.value === 'UNKNOWN'
    ? sportId.value === null
    : !!selected.value?.enabled && sportsDomain.value,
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
    data.value = null
    mode.value = 'UNKNOWN'
    sportId.value = null
    confirmed.value = busy.value = blocked.value = saved.value = discard.value = false
    feedback.value = ''
    uncertain.value = null
    known.value = {}
    page.value = 1
    keyword.value = search.value = ''
    keys.clear()
  },
  { flush: 'sync' },
)
watch(data, (v) => {
  if (v) {
    mode.value = v.draft.sportRequirement.mode
    sportId.value = v.draft.sportRequirement.sport?.id ?? null
    const s = v.draft.sportRequirement.sport
    if (s) known.value = { ...known.value, [s.id]: s }
    confirmed.value = false
  }
})
watch(catalogData, (v) => {
  if (v)
    known.value = {
      ...known.value,
      ...Object.fromEntries(v.items.map((s) => [s.id, { ...s, enabled: true }])),
    }
})
watch(
  [mode, sportId],
  () => {
    confirmed.value = false
  },
  { flush: 'sync' },
)
function hidePrivate() {
  data.value = null
  sportId.value = null
  uncertain.value = null
  confirmed.value = false
  keys.clear()
  known.value = {}
}
watch(status, (code) => {
  if ([401, 403, 404].includes(code)) hidePrivate()
})
function chooseMode(event: Event) {
  const target = event.target
  if (target && 'value' in target && (target.value === 'UNKNOWN' || target.value === 'SELECTED')) {
    mode.value = target.value
    if (mode.value === 'UNKNOWN') sportId.value = null
  }
}
function chooseSport(event: Event) {
  const target = event.target
  if (target && 'value' in target && typeof target.value === 'string')
    sportId.value = target.value || null
}
function find() {
  if (page.value === 1 && keyword.value === search.value.trim()) void catalog.reload()
  else {
    page.value = 1
    keyword.value = search.value.trim()
  }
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
      mode.value = data.value.draft.sportRequirement.mode
      sportId.value = data.value.draft.sportRequirement.sport?.id ?? null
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
      uncertain.value ?? updateBody(data.value.draft.teamVersion, mode.value, sportId.value),
    snapshot = capture()
  busy.value = true
  feedback.value = ''
  try {
    await teamSportApi.save(id.value, body, keys.forRequest('team-sport-save', id.value, body))
    if (!current(snapshot)) return
    saved.value = true
    uncertain.value = null
    confirmed.value = false
    await reload()
    if (current(snapshot)) {
      feedback.value = error.value
        ? '保存回执已收到，但最新团队未能读取，请重读，不要再次保存。'
        : '团队运动项目已保存。仅修改私有工作稿，提交审核后才冻结新快照。'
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
      uncertain.value = { ...body }
      feedback.value += ' 保存结果尚未确认，仅可恢复原请求回执或重读；不会自动重试。'
    }
  } finally {
    if (current(snapshot)) busy.value = false
  }
}
</script>
<template>
  <div class="page-container account-page">
    <div class="breadcrumb">
      <RouterLink :to="`/account/teams/${id}`">团队详情</RouterLink><span>/</span
      ><span>团队运动项目</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>团队运动项目</h1>
        <p>当前队长为体育招募声明一个运动项目，保存到私有工作稿。</p>
      </div>
      <ElButton :disabled="busy || loading" @click="requestReload">重新读取团队项目</ElButton>
    </div>
    <FeedbackAlert
      :message="feedback"
      :type="feedback.startsWith('团队运动项目已保存') ? 'success' : saved ? 'warning' : 'error'"
    />
    <section v-if="discard" class="form-card team-content" role="alert">
      <p>重新读取会放弃本页未保存选择和未确认请求，是否继续？</p>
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
      <section v-if="data" class="form-card team-content sport-settings-section">
        <h2>{{ data.team.name }}</h2>
        <p>读取时团队版本 {{ data.draft.teamVersion }} · {{ data.draft.reviewStatus }}</p>
        <p>
          与招募正文、岗位及时间共用团队版本。保存不会公开或自动送审，也不会暂停旧已审招募；提交复审时才暂停。
        </p>
        <p v-if="!coherent" role="alert">两次读取的团队版本或状态不一致，请重新读取后再编辑。</p>
        <p v-else-if="!ready" role="status">
          当前团队、来源、截止或审核状态不支持此保存；待审须先撤回，已审须先明确开启招募修订。{{
            data.sourceError
          }}
        </p>
        <p v-if="!sportsDomain" role="status">
          仅体育领域可指定项目；若保留了过时声明，可明确选择未填写清空。
        </p>
        <p>
          已保存项目：{{ data.draft.sportRequirement.sport?.name ?? '未填写'
          }}<span v-if="data.draft.sportRequirement.sport?.enabled === false">（当前已停用）</span>
        </p>
        <form class="team-form" @submit.prevent="save(false)">
          <fieldset :disabled="disabled">
            <legend>本次项目声明</legend>
            <label for="team-sport-mode">声明方式</label
            ><select id="team-sport-mode" :value="mode" @change="chooseMode">
              <option value="UNKNOWN">未填写</option>
              <option value="SELECTED" :disabled="!sportsDomain">指定一个运动项目</option>
            </select>
            <div v-if="mode === 'SELECTED'" class="sport-catalog">
              <p v-if="selected?.enabled === false" role="alert">
                所选项目当前已停用，请改选启用项目或清空声明。
              </p>
              <div class="sport-search">
                <label for="team-sport-search">查找启用项目</label
                ><input
                  id="team-sport-search"
                  v-model="search"
                  maxlength="80"
                  @keydown.enter.prevent="find"
                /><ElButton :disabled="catalogLoading" @click="find">查找项目</ElButton>
              </div>
              <ReadState
                :loading="catalogLoading"
                :error="catalogError"
                :status="catalogStatus"
                @retry="catalog.reload"
              >
                <template v-if="catalogData"
                  ><label for="team-sport-id">运动项目</label
                  ><select id="team-sport-id" :value="sportId ?? ''" @change="chooseSport">
                    <option value="">请选择项目</option>
                    <option
                      v-if="selected && !catalogData.items.some((s) => s.id === selected?.id)"
                      :value="selected.id"
                      :disabled="!selected.enabled"
                    >
                      {{ selected.name }}{{ selected.enabled ? '（已选）' : '（已停用）' }}
                    </option>
                    <option v-for="s in catalogData.items" :key="s.id" :value="s.id">
                      {{ s.name }}
                    </option>
                  </select>
                  <p v-if="!catalogData.items.length" role="status">
                    没有可选择的启用项目，可调整搜索或保存未填写；不会自动指定。
                  </p>
                  <div class="sport-pagination">
                    <ElButton :disabled="page <= 1 || catalogLoading" @click="page--"
                      >上一页项目</ElButton
                    ><span>第 {{ page }} 页</span
                    ><ElButton
                      :disabled="page * 20 >= catalogData.total || catalogLoading"
                      @click="page++"
                      >下一页项目</ElButton
                    >
                  </div></template
                >
              </ReadState>
            </div>
            <p v-if="dirty" role="status">本页有未保存的项目声明。</p>
            <label class="sport-check"
              ><input
                id="team-sport-confirm"
                v-model="confirmed"
                type="checkbox"
                :disabled="!dirty || !valid"
              />确认保存本次团队运动项目</label
            >
          </fieldset>
          <ElButton
            type="primary"
            native-type="submit"
            :disabled="disabled || !confirmed || !dirty || !valid"
            :loading="busy"
            >保存团队项目</ElButton
          >
        </form>
        <div v-if="uncertain" role="alert">
          <p>原请求已固定，恢复回执不会恢复旧内容或覆盖当前新状态。</p>
          <ElButton :disabled="busy || loading" @click="save(true)">恢复原请求回执</ElButton>
        </div>
        <p>
          仅声明团队运动项目，不读取个人运动意愿，不自动入队，也不代表体育位置、水平、场地或时间条件已满足。审核快照保留提交时名称；当前启用状态由服务端复核。
        </p>
      </section>
    </ReadState>
  </div>
</template>
