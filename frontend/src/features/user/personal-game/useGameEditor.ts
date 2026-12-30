import { gamePreferenceApi as api } from './api'
import { toIntent, sameIntent, validIntent, type Intent } from './model'
import { computed, ref, shallowRef, watch } from 'vue'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { ApiError, errorMessage } from '../../../api/http'
/** One private version; choices never grant matching or public use. */
export function useGameEditor() {
  const page = usePageRead(api.readIntent, { private: true })
  const choice = shallowRef<Intent | null>(null),
    confirmed = ref(false),
    busy = ref(false),
    blocked = ref(false),
    discard = ref(false),
    feedback = ref(''),
    saved = ref(false)
  const dirty = computed(
    () =>
      !!page.data.value &&
      choice.value !== null &&
      !sameIntent(choice.value, toIntent(page.data.value)),
  )
  const disabled = computed(
    () =>
      busy.value ||
      blocked.value ||
      page.loading.value ||
      !!page.error.value ||
      page.session.loading ||
      !!page.session.error ||
      !page.session.user,
  )
  const canSave = computed(
    () =>
      !disabled.value &&
      !!page.data.value &&
      page.data.value.version < Number.MAX_SAFE_INTEGER &&
      choice.value !== null &&
      validIntent(choice.value) &&
      dirty.value &&
      confirmed.value,
  )
  function clear() {
    choice.value = null
    page.data.value = null
    confirmed.value = false
    busy.value = blocked.value = discard.value = saved.value = false
    feedback.value = ''
  }
  watch([() => page.session.user?.id, () => page.session.authGeneration], clear, { flush: 'sync' })
  watch(
    page.data,
    (p) => {
      if (p) {
        choice.value = toIntent(p)
        confirmed.value = false
      }
    },
    { flush: 'sync' },
  )
  watch(
    choice,
    () => {
      confirmed.value = false
      saved.value = false
      feedback.value = ''
    },
    { flush: 'sync' },
  )
  watch(page.status, (code) => {
    if (code === 401 && page.session.user)
      page.session.clearIfCurrent(page.session.user.id, page.session.authGeneration)
    if ([401, 403, 404].includes(code)) {
      choice.value = null
      page.data.value = null
    }
  })
  async function reload() {
    if (busy.value) return
    const snapshot = page.capture()
    discard.value = false
    confirmed.value = false
    saved.value = false
    await page.reload()
    if (!page.current(snapshot)) return
    if (!page.error.value) {
      if (page.data.value) choice.value = toIntent(page.data.value)
      blocked.value = false
      feedback.value = '已读取服务器状态。请核对后重新选择；不会自动恢复或重试上次保存。'
    }
  }
  function requestRead() {
    if (dirty.value || blocked.value) discard.value = true
    else void reload()
  }
  async function save() {
    if (!canSave.value || !page.data.value || choice.value === null) return
    const snapshot = page.capture(),
      version = page.data.value.version,
      body = structuredClone(choice.value)
    busy.value = true
    feedback.value = ''
    saved.value = false
    try {
      const result = await api.saveIntent(version, body)
      if (!page.current(snapshot)) return
      page.data.value = result
      confirmed.value = false
      saved.value = true
      feedback.value = '私人游戏意愿已保存。其他资料与授权未改变。'
    } catch (cause) {
      if (!page.current(snapshot)) return
      confirmed.value = false
      feedback.value = errorMessage(cause)
      const code = cause instanceof ApiError ? cause.status : 0
      if (code === 400) feedback.value += ' 已保留选择，请调整后重新确认。'
      else if ([401, 403, 404].includes(code)) {
        page.status.value = code
        page.error.value = feedback.value
        choice.value = null
        page.data.value = null
      } else {
        blocked.value = true
        feedback.value +=
          code === 409
            ? ' 本页选择尚未保存，请读取服务器状态后重新选择。'
            : ' 保存结果尚未确认，请稍后读取服务器状态；不会自动重试。'
      }
    } finally {
      if (page.current(snapshot)) busy.value = false
    }
  }
  return {
    ...page,
    choice,
    confirmed,
    busy,
    blocked,
    discard,
    feedback,
    saved,
    dirty,
    disabled,
    canSave,
    reload,
    requestRead,
    save,
  }
}
