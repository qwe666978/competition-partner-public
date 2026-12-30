import { ref, watch } from 'vue'
import { errorMessage } from '../api/http'
import type { usePageRead } from '../features/competition/moderation/usePageRead'

type Identity = Pick<
  ReturnType<typeof usePageRead>,
  'session' | 'capture' | 'current' | 'reload' | 'error'
>

/** The reply to an old session must not touch a new account's form or overwrite its feedback. */
export function useWorkspaceAction(page: Identity) {
  const busy = ref(false)
  const feedback = ref('')
  const failed = ref(false)
  let serial = 0
  watch(
    () => page.session.authGeneration,
    () => {
      serial++
      busy.value = false
      feedback.value = ''
      failed.value = false
    },
  )
  async function perform(write: () => Promise<unknown>, success: string, refresh = true) {
    if (busy.value || !page.session.user) return false
    const identity = page.capture()
    const token = ++serial
    busy.value = true
    feedback.value = ''
    failed.value = false
    try {
      await write()
      if (!page.current(identity)) return false
      if (refresh) await page.reload()
      if (!page.current(identity)) return false
      if (page.error.value) {
        failed.value = true
        feedback.value = '操作已保存。请重新读取最新信息，无需再次提交。'
      } else feedback.value = success
      return true
    } catch (cause) {
      if (page.current(identity)) {
        feedback.value = errorMessage(cause)
        failed.value = true
      }
      return false
    } finally {
      if (token === serial) busy.value = false
    }
  }
  return { busy, feedback, failed, perform }
}
