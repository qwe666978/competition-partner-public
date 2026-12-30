import {
  computed,
  onBeforeUnmount,
  onMounted,
  reactive,
  ref,
  shallowRef,
  watch,
  type Ref,
} from 'vue'
import { ApiError, errorMessage } from '../../../api/http'
import { useSessionStore } from '../../../stores/session'
import type { AdminSport } from '../sport-catalog/api'
import {
  scaleApi,
  validCommand,
  type ScaleCommand,
  type ScaleDetail,
  type ScalePage,
  type ScaleSummary,
} from './api'

export function useScaleEditor(parent: Ref<AdminSport>) {
  const session = useSessionStore()
  const admin = computed(
    () => session.initialized && !session.loading && !!session.user?.roles.includes('ADMIN'),
  )
  const data = shallowRef<ScalePage | null>(null),
    selected = shallowRef<ScaleDetail | null>(null)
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
  let nextKey = 0,
    epoch = 0,
    readId = 0
  const blank = () => ({ key: ++nextKey, code: '', name: '' })
  const form = reactive({ code: '', name: '', reason: '', levels: [blank(), blank()] })
  const capture = () =>
    `${epoch}:${session.user?.id}:${session.authGeneration}:${admin.value}:${parent.value.id}`
  const dirty = computed(
    () =>
      !!form.code ||
      !!form.name ||
      !!form.reason ||
      confirmed.value ||
      form.levels.some((l) => !!l.code || !!l.name) ||
      form.levels.length !== 2,
  )
  const command = computed<ScaleCommand>(() =>
    selected.value
      ? {
          kind: 'state',
          scale: selected.value,
          enabled: !selected.value.enabled,
          reason: form.reason,
        }
      : {
          kind: 'create',
          code: form.code,
          name: form.name,
          levels: form.levels.map((l) => ({ code: l.code, name: l.name })),
          reason: form.reason,
        },
  )
  const canSave = computed(
    () =>
      admin.value &&
      !!data.value &&
      !loading.value &&
      !busy.value &&
      !blocked.value &&
      confirmed.value &&
      validCommand(command.value),
  )
  function clear() {
    selected.value = null
    Object.assign(form, { code: '', name: '', reason: '', levels: [blank(), blank()] })
    confirmed.value = false
  }
  function denied(code: number) {
    if (code === 401 && session.user)
      session.clearIfCurrent(session.user.id, session.authGeneration)
    if (code === 403) {
      data.value = selected.value = null
      error.value = '管理权限已变化，请核对账号后重新读取。'
      status.value = 403
    }
  }
  async function reload() {
    if (!admin.value || busy.value) return
    const identity = capture(),
      request = ++readId
    data.value = null
    selected.value = null
    error.value = ''
    status.value = 0
    loading.value = true
    try {
      const result = await scaleApi.list(parent.value.id, page.value, keyword.value)
      if (identity !== capture() || request !== readId) return
      data.value = result
      blocked.value = false
      message.value = ''
      clear()
    } catch (e) {
      if (identity !== capture() || request !== readId) return
      status.value = e instanceof ApiError ? e.status : 0
      error.value = errorMessage(e)
      denied(status.value)
    } finally {
      if (identity === capture() && request === readId) loading.value = false
    }
  }
  async function choose(row: ScaleSummary) {
    if (
      !admin.value ||
      loading.value ||
      busy.value ||
      blocked.value ||
      dirty.value ||
      !data.value?.items.includes(row)
    )
      return
    const identity = capture(),
      request = ++readId
    selected.value = null
    loading.value = true
    message.value = ''
    error.value = ''
    status.value = 0
    try {
      const result = await scaleApi.detail(parent.value.id, row.id)
      if (identity !== capture() || request !== readId) return
      clear()
      selected.value = result
    } catch (e) {
      if (identity !== capture() || request !== readId) return
      status.value = e instanceof ApiError ? e.status : 0
      error.value = errorMessage(e)
      denied(status.value)
    } finally {
      if (identity === capture() && request === readId) loading.value = false
    }
  }
  function cancel() {
    if (!busy.value && !loading.value && !blocked.value) {
      clear()
      message.value = ''
    }
  }
  function add() {
    if (!selected.value && !busy.value && !blocked.value && form.levels.length < 20)
      form.levels.push(blank())
  }
  function remove(i: number) {
    if (!selected.value && !busy.value && !blocked.value && form.levels.length > 2)
      form.levels.splice(i, 1)
  }
  function move(i: number, step: number) {
    const j = i + step
    if (selected.value || busy.value || blocked.value || j < 0 || j >= form.levels.length) return
    const [row] = form.levels.splice(i, 1)
    if (row) form.levels.splice(j, 0, row)
  }
  async function save() {
    if (!canSave.value) return
    const identity = capture(),
      c = structuredClone(command.value)
    busy.value = true
    message.value = ''
    try {
      await scaleApi.write(parent.value.id, c)
      if (identity !== capture()) return
      busy.value = false
      clear()
      await reload()
      if (identity === capture())
        message.value = data.value
          ? '量表操作已保存；列表已重新读取。定义不会自动转换旧资料。'
          : '量表操作已保存，但列表未能读取，请先核对服务器状态。'
    } catch (e) {
      if (identity !== capture()) return
      blocked.value = true
      confirmed.value = false
      const code = e instanceof ApiError ? e.status : 0
      message.value =
        code === 409
          ? '编码、状态版本或启用条件冲突。请重新读取；已有启用版须先明确停用，不会自动替换。'
          : code === 429
            ? '操作过于频繁，请等待后重新读取；本次不再提交。'
            : code === 401 || code === 403
              ? '登录或管理权限已变化，请重新核对账号。'
              : code === 0 || code >= 500
                ? '保存结果尚未确认，可能已经成功。请按原编码重新读取，不能自动重试。'
                : errorMessage(e)
      denied(code)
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
    [() => session.user?.id, () => session.authGeneration, admin, () => parent.value.id],
    () => {
      epoch++
      readId++
      data.value = selected.value = null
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
    selected,
    form,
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
    dirty,
    canSave,
    reload,
    choose,
    cancel,
    add,
    remove,
    move,
    save,
  }
}
