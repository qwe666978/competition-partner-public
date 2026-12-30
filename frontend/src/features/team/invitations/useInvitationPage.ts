import { ref, watch, computed } from 'vue'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { actionKeys } from '../../competition/moderation/actionKeys'
import { ApiError, errorMessage } from '../../../api/http'
export function useInvitationPage<T>(read: () => Promise<T>, key: () => unknown = () => 0) {
  const page = usePageRead(read, { private: true, key }),
    busy = ref(false),
    blocked = ref(false),
    saved = ref(false),
    feedback = ref(''),
    actionStatus = ref(0),
    keys = actionKeys()
  const disabled = computed(
    () => busy.value || blocked.value || saved.value || page.loading.value || !!page.error.value,
  )
  watch([key, () => page.session.user?.id, () => page.session.authGeneration], () => {
    busy.value = blocked.value = saved.value = false
    feedback.value = ''
    actionStatus.value = 0
    keys.clear()
  })
  async function refresh() {
    if (busy.value) return
    const snapshot = page.capture()
    await page.reload()
    if (page.current(snapshot) && !page.error.value) {
      blocked.value = saved.value = false
      actionStatus.value = 0
      feedback.value = ''
    }
  }
  async function write(
    operation: string,
    target: string,
    body: unknown,
    send: (key: string) => Promise<unknown>,
  ) {
    if (disabled.value || !page.session.user) return
    const snapshot = page.capture()
    busy.value = true
    feedback.value = ''
    try {
      await send(keys.forRequest(operation, target, body))
      if (!page.current(snapshot)) return
      saved.value = true
      await page.reload()
      if (page.current(snapshot))
        feedback.value = page.error.value
          ? '操作已保存，但最新记录未读取，请重新读取，不要重复提交。'
          : '操作已保存，请核对最新记录。'
    } catch (cause) {
      if (page.current(snapshot)) {
        feedback.value = errorMessage(cause)
        if (cause instanceof ApiError && [401, 403, 404, 409].includes(cause.status)) {
          blocked.value = true
          if (cause.status !== 409) actionStatus.value = cause.status
        }
      }
    } finally {
      if (page.current(snapshot)) busy.value = false
    }
  }
  return { ...page, busy, blocked, saved, feedback, actionStatus, disabled, refresh, write }
}
