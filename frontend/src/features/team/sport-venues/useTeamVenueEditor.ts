import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { onBeforeRouteLeave, onBeforeRouteUpdate } from 'vue-router'
import { teamVenueApi } from './api'
import {
  empty,
  choiceOf,
  same,
  validChoice,
  updateBody,
  type Choice,
  type City,
  type Venue,
  type Update,
} from './model'
import { consistent, editable } from '../drafts/context'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { actionKeys } from '../../competition/moderation/actionKeys'
import { ApiError, errorMessage } from '../../../api/http'

export function useTeamVenueEditor(id: () => string) {
  const read = usePageRead(() => teamVenueApi.context(id()), { private: true, key: id })
  const { data, session, loading, error, status, capture, current, reload } = read
  const choice = ref<Choice>(empty()),
    city = ref<City | null>(null),
    known = ref<Record<string, Venue>>({})
  const confirmed = ref(false),
    busy = ref(false),
    catalogBusy = ref(false),
    catalogUnavailable = ref(false)
  const blocked = ref(false),
    saved = ref(false),
    feedback = ref(''),
    discard = ref(false)
  const uncertain = ref<Update | null>(null),
    keys = actionKeys()
  const coherent = computed(() => !!data.value && consistent(data.value, id()))
  const sportsDomain = computed(() => data.value?.source?.content.categoryCode === 'SPORTS')
  const ready = computed(
    () =>
      !!data.value &&
      editable(data.value, id()) &&
      data.value.draft.teamVersion < Number.MAX_SAFE_INTEGER,
  )
  const dirty = computed(
    () => !!data.value && !same(choice.value, choiceOf(data.value.draft.sportVenueRequirement)),
  )
  const selected = computed(() =>
    choice.value.venueIds.map((id) => known.value[id]).filter((v): v is Venue => !!v),
  )
  const valid = computed(
    () =>
      validChoice(choice.value) &&
      (choice.value.mode === 'UNKNOWN' ||
        (sportsDomain.value &&
          city.value?.id === choice.value.cityId &&
          city.value.enabled &&
          !catalogUnavailable.value &&
          selected.value.length === choice.value.venueIds.length &&
          selected.value.every((v) => v.enabled))),
  )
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
  function hidePrivate() {
    data.value = null
    choice.value = empty()
    city.value = null
    known.value = {}
    uncertain.value = null
    confirmed.value = false
    keys.clear()
  }
  watch(
    [id, () => session.user?.id, () => session.authGeneration],
    () => {
      hidePrivate()
      busy.value =
        catalogBusy.value =
        catalogUnavailable.value =
        blocked.value =
        saved.value =
        discard.value =
          false
      feedback.value = ''
    },
    { flush: 'sync' },
  )
  watch(data, (value) => {
    if (!value) return
    const r = value.draft.sportVenueRequirement
    choice.value = choiceOf(r)
    city.value = r.city
    known.value = Object.fromEntries(r.venues.map((v) => [v.id, v]))
    confirmed.value = false
    catalogUnavailable.value = false
  })
  watch(
    choice,
    () => {
      confirmed.value = false
    },
    { deep: true, flush: 'sync' },
  )
  watch(status, (code) => {
    if ([401, 403, 404].includes(code)) hidePrivate()
  })
  function setMode(mode: Choice['mode']) {
    if (disabled.value || !['UNKNOWN', 'SELECTED'].includes(mode)) return
    choice.value = mode === 'UNKNOWN' ? empty() : { mode, cityId: null, venueIds: [] }
    city.value = null
    known.value = {}
    catalogUnavailable.value = false
  }
  function chooseCity(next: Omit<City, 'enabled'>) {
    if (disabled.value) return
    if (
      next.id !== choice.value.cityId &&
      choice.value.venueIds.length &&
      !globalThis.confirm('改城会清空本次已选场地，须重新选择新城市的场地；尚未保存，是否继续？')
    )
      return
    const changed = next.id !== choice.value.cityId
    city.value = { ...next, enabled: true }
    choice.value = {
      mode: 'SELECTED',
      cityId: next.id,
      venueIds: changed ? [] : [...choice.value.venueIds],
    }
    if (changed) known.value = {}
    catalogUnavailable.value = false
    confirmed.value = false
  }
  function catalog(cityId: string, venues: Venue[]) {
    if (choice.value.cityId !== cityId) return
    known.value = { ...known.value, ...Object.fromEntries(venues.map((v) => [v.id, v])) }
    confirmed.value = false
  }
  function toggle(venue: Venue) {
    if (disabled.value || !venue.enabled) return
    const ids = choice.value.venueIds
    if (ids.includes(venue.id))
      choice.value = { ...choice.value, venueIds: ids.filter((id) => id !== venue.id) }
    else if (ids.length < 5) {
      known.value = { ...known.value, [venue.id]: venue }
      choice.value = { ...choice.value, venueIds: [...ids, venue.id] }
    }
  }
  function remove(id: string) {
    if (!disabled.value)
      choice.value = { ...choice.value, venueIds: choice.value.venueIds.filter((v) => v !== id) }
  }
  async function readCurrent() {
    if (busy.value) return
    const mark = capture()
    discard.value = false
    confirmed.value = false
    feedback.value = ''
    await reload()
    if (current(mark) && !error.value) {
      blocked.value = saved.value = false
      uncertain.value = null
      keys.clear()
      feedback.value = '已读取当前团队状态，请核对后重新选择；重读不等于恢复上次保存回执。'
    }
  }
  function requestReload() {
    if (dirty.value || uncertain.value || blocked.value) discard.value = true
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
      replay ? !uncertain.value : disabled.value || !confirmed.value || !dirty.value || !valid.value
    )
      return
    const body = uncertain.value ?? updateBody(data.value.draft.teamVersion, choice.value),
      mark = capture()
    busy.value = true
    feedback.value = ''
    try {
      await teamVenueApi.save(id(), body, keys.forRequest('team-venue-save', id(), body))
      if (!current(mark)) return
      saved.value = true
      uncertain.value = null
      confirmed.value = false
      await reload()
      if (current(mark)) {
        feedback.value = error.value
          ? '保存回执已收到，但最新团队未能读取，请重读，不要再次保存。'
          : replay
            ? '团队场地原回执已恢复。当前工作稿以最新读取为准，不恢复旧内容。'
            : '团队场地已保存。仅修改私有工作稿，提交审核后才冻结新快照。'
        if (!error.value) saved.value = false
      }
    } catch (cause) {
      if (!current(mark)) return
      feedback.value = errorMessage(cause)
      confirmed.value = false
      const code = cause instanceof ApiError ? cause.status : 0
      if ([401, 403, 404].includes(code)) {
        status.value = code
        error.value = feedback.value
        hidePrivate()
      } else if ([409, 429].includes(code)) {
        uncertain.value = null
        blocked.value = true
        feedback.value += ' 当前选择已保留，请重新读取后核对。'
      } else if (code === 0 || code >= 500) {
        uncertain.value = { ...body, venueIds: [...body.venueIds] }
        feedback.value += ' 保存结果尚未确认，仅可恢复原请求回执或重读；不会自动重试。'
      }
    } finally {
      if (current(mark)) busy.value = false
    }
  }
  function unload(event: Event) {
    if (busy.value || dirty.value || uncertain.value) {
      event.preventDefault()
      Object.assign(event, { returnValue: '' })
    }
  }
  globalThis.addEventListener('beforeunload', unload)
  onBeforeUnmount(() => globalThis.removeEventListener('beforeunload', unload))
  const leave = () =>
    !busy.value &&
    ((!dirty.value && !uncertain.value) ||
      globalThis.confirm('离开会放弃本页未保存的团队场地或未确认请求，是否继续？'))
  onBeforeRouteLeave(leave)
  onBeforeRouteUpdate(leave)
  return {
    ...read,
    choice,
    city,
    selected,
    confirmed,
    busy,
    catalogBusy,
    catalogUnavailable,
    blocked,
    saved,
    feedback,
    discard,
    uncertain,
    coherent,
    sportsDomain,
    ready,
    dirty,
    valid,
    disabled,
    setMode,
    chooseCity,
    catalog,
    toggle,
    remove,
    readCurrent,
    requestReload,
    save,
  }
}
