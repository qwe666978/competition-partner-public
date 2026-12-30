import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'

import { teamRegionApi, type RegionContext } from './api'
import { updateBody, type RegionUpdate, type RegionItem } from './editorModel'
// Only the bounded public dictionary is used; no personal profile endpoint is called.

import { consistent, editable } from '../drafts/context'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { actionKeys } from '../../competition/moderation/actionKeys'
import { ApiError, errorMessage } from '../../../api/http'

function coherentContext(value: RegionContext | null, id: string) {
  if (!value || !consistent(value, id)) return false
  return [value.parent, value.gameParent].every(
    (p) =>
      p.teamId === id &&
      p.teamVersion === value.draft.teamVersion &&
      p.reviewStatus === value.draft.reviewStatus &&
      p.lifecycle === value.draft.lifecycle,
  )
}
export function useTeamRegionEditor() {
  const route = useRoute(),
    id = computed(() => String(route.params.id ?? ''))
  const { session, data, loading, error, status, capture, current, reload, retry } = usePageRead(
    () => teamRegionApi.context(id.value),
    { private: true, key: () => id.value },
  )
  const mode = ref<'UNKNOWN' | 'SELECTED'>('UNKNOWN'),
    regionId = ref<string | null>(null),
    confirmed = ref(false),
    busy = ref(false),
    blocked = ref(false),
    saved = ref(false),
    feedback = ref(''),
    discard = ref(false),
    uncertain = ref<RegionUpdate | null>(null),
    keys = actionKeys()
  const page = ref(1),
    keyword = ref(''),
    search = ref(''),
    known = ref<Record<string, RegionItem>>({})
  const catalog = usePageRead(
    async () => {
      const g = data.value?.parent.gamePlatformRequirement.platform
      if (
        !coherentContext(data.value, id.value) ||
        !g?.enabled ||
        !data.value?.gameParent.gameRequirement.game?.enabled ||
        g.gameId !== data.value.gameParent.gameRequirement.game.id ||
        data.value.source?.content.categoryCode !== 'ESPORTS'
      )
        return { items: [], page: page.value, size: 20, total: 0 }
      return teamRegionApi.catalog(g, page.value, keyword.value)
    },
    {
      private: true,
      key: () =>
        `${id.value}/${data.value?.parent.gamePlatformRequirement.platform?.id ?? ''}/${data.value?.parent.teamVersion ?? ''}/${data.value?.parent.gamePlatformRequirement.platform?.enabled ?? ''}/${data.value?.gameParent.gameRequirement.game?.id ?? ''}/${data.value?.gameParent.gameRequirement.game?.enabled ?? ''}/${coherentContext(data.value, id.value)}/${page.value}/${keyword.value}`,
    },
  )
  const catalogData = catalog.data,
    catalogLoading = catalog.loading,
    catalogError = catalog.error,
    catalogStatus = catalog.status
  const selected = computed(() => (regionId.value ? known.value[regionId.value] : null))
  const gamesDomain = computed(() => data.value?.source?.content.categoryCode === 'ESPORTS')
  const coherent = computed(() => coherentContext(data.value, id.value))
  const ready = computed(
    () =>
      !!data.value &&
      coherent.value &&
      editable(data.value, id.value) &&
      data.value.draft.teamVersion < Number.MAX_SAFE_INTEGER &&
      (gamesDomain.value || mode.value === 'UNKNOWN'),
  )
  const dirty = computed(
    () =>
      !!data.value &&
      (data.value.draft.gameRegionRequirement.mode !== mode.value ||
        (data.value.draft.gameRegionRequirement.region?.id ?? null) !== regionId.value),
  )
  const valid = computed(() =>
    mode.value === 'UNKNOWN'
      ? regionId.value === null
      : !!selected.value?.enabled &&
        gamesDomain.value &&
        !!data.value?.parent.gamePlatformRequirement.platform?.enabled &&
        !!data.value?.gameParent.gameRequirement.game?.enabled &&
        data.value.parent.gamePlatformRequirement.platform.gameId ===
          data.value.gameParent.gameRequirement.game.id &&
        selected.value.platformId === data.value.parent.gamePlatformRequirement.platform.id,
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
      regionId.value = null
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
  watch(
    () =>
      `${data.value?.parent.gamePlatformRequirement.platform?.id ?? ''}/${data.value?.parent.teamVersion ?? ''}/${data.value?.parent.gamePlatformRequirement.platform?.enabled ?? ''}/${data.value?.gameParent.gameRequirement.game?.id ?? ''}/${data.value?.gameParent.gameRequirement.game?.enabled ?? ''}`,
    () => {
      known.value = {}
      page.value = 1
      search.value = keyword.value = ''
    },
    { flush: 'sync' },
  )
  watch(data, (v) => {
    if (v) {
      mode.value = v.draft.gameRegionRequirement.mode
      regionId.value = v.draft.gameRegionRequirement.region?.id ?? null
      const s = v.draft.gameRegionRequirement.region
      if (s) known.value = { ...known.value, [s.id]: s }
      confirmed.value = false
    }
  })
  watch(catalogData, (v) => {
    if (v)
      known.value = {
        ...known.value,
        ...Object.fromEntries(
          v.items.map((s) => [
            s.id,
            {
              ...s,
              platformId: data.value?.parent.gamePlatformRequirement.platform?.id ?? '',
              enabled: true,
            },
          ]),
        ),
      }
  })
  watch(
    [mode, regionId],
    () => {
      confirmed.value = false
    },
    { flush: 'sync' },
  )
  function hidePrivate() {
    data.value = null
    regionId.value = null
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
    if (
      target &&
      'value' in target &&
      (target.value === 'UNKNOWN' || target.value === 'SELECTED')
    ) {
      mode.value = target.value
      if (mode.value === 'UNKNOWN') regionId.value = null
    }
  }
  function chooseRegion(event: Event) {
    const target = event.target
    if (target && 'value' in target && typeof target.value === 'string')
      regionId.value = target.value || null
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
        mode.value = data.value.draft.gameRegionRequirement.mode
        regionId.value = data.value.draft.gameRegionRequirement.region?.id ?? null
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
        uncertain.value ?? updateBody(data.value.draft.teamVersion, mode.value, regionId.value),
      snapshot = capture()
    busy.value = true
    feedback.value = ''
    try {
      await teamRegionApi.save(id.value, body, keys.forRequest('team-region-save', id.value, body))
      if (!current(snapshot)) return
      saved.value = true
      uncertain.value = null
      confirmed.value = false
      await reload()
      if (current(snapshot)) {
        feedback.value = error.value
          ? '保存回执已收到，但最新团队未能读取，请重读，不要再次保存。'
          : replay
            ? '原请求回执已恢复。已重新读取当前团队，不会恢复旧内容。'
            : '团队区服要求已保存。仅修改私有工作稿，提交审核后才冻结新快照。'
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
        if (code === 401 && session.user)
          session.clearIfCurrent(session.user.id, session.authGeneration)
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
  return {
    id,
    session,
    data,
    loading,
    error,
    status,
    retry,
    mode,
    regionId,
    confirmed,
    busy,
    saved,
    feedback,
    discard,
    uncertain,
    page,
    search,
    catalog,
    catalogData,
    catalogLoading,
    catalogError,
    catalogStatus,
    selected,
    gamesDomain,
    coherent,
    ready,
    dirty,
    valid,
    disabled,
    chooseMode,
    chooseRegion,
    find,
    readCurrent,
    requestReload,
    save,
  }
}
