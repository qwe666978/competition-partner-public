import { ref, watch } from 'vue'
import { usePageRead } from '../competition/moderation/usePageRead'
import { useReviewWrite } from './useReviewWrite'

/** Shared by the public identity and per-experience confirmation forms. Memory only. */
export function usePublicResumeEditor<T>(
  read: () => Promise<T>,
  key: () => string,
  dirty: () => boolean,
) {
  const reader = usePageRead(read, { private: true, key })
  const discard = ref(false)
  const command = useReviewWrite(
    () => `${key()}:${reader.session.user?.id}:${reader.session.authGeneration}`,
    (code, message) => {
      reader.status.value = code
      reader.error.value = message
      reader.data.value = null
    },
  )
  watch(
    () => command.state.done,
    (done) => {
      if (done) reader.data.value = null
    },
  )
  watch(
    [key, () => reader.session.user?.id, () => reader.session.authGeneration],
    () => {
      discard.value = false
    },
    { flush: 'sync' },
  )
  async function reload() {
    if (command.state.busy || reader.loading.value) return
    const token = reader.capture()
    discard.value = false
    reader.data.value = null
    await reader.reload()
    if (reader.current(token) && reader.data.value && !reader.error.value) command.reset()
  }
  function requestRead() {
    if (dirty() || command.state.uncertain || command.state.confirmed) discard.value = true
    else void reload()
  }
  return { ...reader, command, discard, reread: reload, requestRead }
}
