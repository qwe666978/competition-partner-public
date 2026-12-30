import { computed, onBeforeUnmount, onMounted, reactive, ref, shallowRef, watch } from 'vue'
import { ApiError, errorMessage } from '../../../api/http'
import { useSessionStore } from '../../../stores/session'
import {
  regionCatalogApi as api,
  validCommand,
  type AdminRegion,
  type RegionPage,
  type RegionCommand,
} from './api'
import type { Ref } from 'vue'
import type { AdminGame } from '../game-catalog/api'
import type { AdminPlatform } from '../game-platform-catalog/api'
import { validId } from '../../user/personal-sport/model'

export function useRegionEditor(game: Ref<AdminGame>, parent: Ref<AdminPlatform>) {
  const session = useSessionStore()
  const admin = computed(() => session.initialized && !!session.user?.roles.includes('ADMIN'))
  const validScope = computed(
    () =>
      validId(game.value.id) && validId(parent.value.id) && parent.value.gameId === game.value.id,
  )
  const data = shallowRef<RegionPage | null>(null)
  const loading = ref(false),
    busy = ref(false),
    blocked = ref(false),
    confirmed = ref(false)
  const error = ref(''),
    message = ref(''),
    status = ref(0),
    page = ref(1),
    keyword = ref(''),
    search = ref('')
  const selected = shallowRef<AdminRegion | null>(null)
  const form = reactive({
    kind: 'create' as 'create' | 'name' | 'state',
    code: '',
    name: '',
    reason: '',
    enabled: false,
  })
  let epoch = 0,
    readId = 0
  const capture = () =>
    `${epoch}:${session.user?.id}:${session.authGeneration}:${admin.value}:${game.value.id}:${parent.value.id}:${parent.value.gameId}`
  const command = computed<RegionCommand | null>(() =>
    form.kind === 'create'
      ? { kind: 'create', code: form.code, name: form.name, reason: form.reason }
      : selected.value
        ? form.kind === 'name'
          ? { kind: 'name', region: selected.value, name: form.name, reason: form.reason }
          : { kind: 'state', region: selected.value, enabled: form.enabled, reason: form.reason }
        : null,
  )
  const dirty = computed(
    () => !!selected.value || !!form.code || !!form.name || !!form.reason || confirmed.value,
  )
  const canSave = computed(
    () =>
      admin.value &&
      validScope.value &&
      !!data.value &&
      !loading.value &&
      !busy.value &&
      !blocked.value &&
      confirmed.value &&
      !!command.value &&
      validCommand(command.value),
  )
  function clear() {
    selected.value = null
    Object.assign(form, { kind: 'create', code: '', name: '', reason: '', enabled: false })
    confirmed.value = false
  }
  async function reload() {
    if (!admin.value || busy.value) return
    if (!validScope.value) {
      data.value = null
      error.value = '游戏与平台来源无法核对，请返回上一级重新读取。'
      status.value = 400
      return
    }
    const identity = capture(),
      request = ++readId
    data.value = null
    error.value = ''
    status.value = 0
    loading.value = true
    try {
      const result = await api.list(game.value.id, parent.value.id, page.value, keyword.value)
      if (identity !== capture() || request !== readId) return
      data.value = result
      blocked.value = false
      message.value = ''
      clear()
    } catch (e) {
      if (identity !== capture() || request !== readId) return
      status.value = e instanceof ApiError ? e.status : 0
      error.value = errorMessage(e)
      if (status.value === 401 && session.user)
        session.clearIfCurrent(session.user.id, session.authGeneration)
    } finally {
      if (identity === capture() && request === readId) loading.value = false
    }
  }
  function choose(s: AdminRegion, kind: 'name' | 'state') {
    if (
      busy.value ||
      loading.value ||
      blocked.value ||
      dirty.value ||
      !data.value?.items.includes(s)
    )
      return
    selected.value = { ...s }
    Object.assign(form, { kind, code: s.code, name: s.name, enabled: !s.enabled, reason: '' })
    confirmed.value = false
    message.value = ''
  }
  function cancel() {
    if (!busy.value && !blocked.value) {
      clear()
      message.value = ''
    }
  }
  async function save() {
    if (!canSave.value || !command.value) return
    const identity = capture(),
      c = structuredClone(command.value)
    busy.value = true
    message.value = ''
    try {
      await api.write(game.value.id, parent.value.id, c)
      if (identity !== capture()) return
      busy.value = false
      clear()
      await reload()
      if (identity === capture())
        message.value = data.value
          ? '操作已保存；列表已重新读取，当前状态以服务器为准。'
          : '操作已保存，但列表未能重新读取，请先核对服务器状态。'
    } catch (e) {
      if (identity !== capture()) return
      blocked.value = true
      confirmed.value = false
      const code = e instanceof ApiError ? e.status : 0
      message.value =
        code === 409
          ? '编码已存在或版本已变化。请重新读取并核对原记录，不要重复提交。'
          : code === 401 || code === 403
            ? '登录或管理权限已变化，请重新登录并核对权限。'
            : code === 429
              ? '操作过于频繁，请等待限流窗口后重新读取。'
              : code === 0 || code >= 500
                ? '保存结果尚未确认，可能已经成功。请按编码搜索并重新读取，不能自动重试。'
                : errorMessage(e)
      if (code === 401 && session.user)
        session.clearIfCurrent(session.user.id, session.authGeneration)
    } finally {
      if (identity === capture()) busy.value = false
    }
  }
  watch(
    form,
    () => {
      confirmed.value = false
    },
    { flush: 'sync' },
  )
  watch(
    [
      () => session.user?.id,
      () => session.authGeneration,
      admin,
      () => game.value.id,
      () => parent.value.id,
      () => parent.value.gameId,
    ],
    () => {
      epoch++
      readId++
      data.value = null
      loading.value = busy.value = blocked.value = false
      error.value = message.value = ''
      status.value = 0
      page.value = 1
      keyword.value = search.value = ''
      clear()
      void reload()
    },
    { flush: 'sync' },
  )
  onMounted(() => {
    void reload()
  })
  onBeforeUnmount(() => {
    epoch++
    readId++
  })
  return {
    session,
    admin,
    data,
    loading,
    busy,
    blocked,
    confirmed,
    error,
    message,
    status,
    page,
    keyword,
    search,
    selected,
    form,
    dirty,
    canSave,
    reload,
    choose,
    cancel,
    save,
  }
}
