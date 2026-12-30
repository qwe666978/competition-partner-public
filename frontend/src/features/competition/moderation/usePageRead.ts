import { computed, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import { ApiError, errorMessage } from '../../../api/http'
import { useSessionStore } from '../../../stores/session'

/** Read-only pages share identity/route isolation; editor inputs remain owned by their page. */
export function usePageRead<T>(
  read: () => Promise<T>,
  options: { private?: boolean; reviewer?: boolean; key?: () => unknown } = {},
) {
  const session = useSessionStore()
  const data = shallowRef<T | null>(null),
    loading = ref(false),
    error = ref('')
  const status = ref(0)
  const errorCode = ref('')
  const reviewer = computed(
    () => session.user?.roles.some((role) => ['MODERATOR', 'ADMIN'].includes(role)) ?? false,
  )
  const permitted = computed(
    () => (!options.private || !!session.user) && (!options.reviewer || reviewer.value),
  )
  let generation = 0
  let readGeneration = 0
  const capture = () => ({
    generation,
    user: session.user?.id,
    auth: session.authGeneration,
    key: options.key?.(),
  })
  const current = (snapshot: ReturnType<typeof capture>) =>
    snapshot.generation === generation &&
    snapshot.user === session.user?.id &&
    snapshot.auth === session.authGeneration &&
    snapshot.key === options.key?.()
  async function reload() {
    if (!permitted.value) return
    const snapshot = capture()
    const request = ++readGeneration
    const isLatest = () => current(snapshot) && request === readGeneration
    loading.value = true
    error.value = ''
    status.value = 0
    errorCode.value = ''
    try {
      const result = await read()
      if (isLatest()) data.value = result
    } catch (cause) {
      if (isLatest()) {
        error.value = errorMessage(cause)
        status.value = cause instanceof ApiError ? cause.status : 0
        errorCode.value = cause instanceof ApiError ? cause.details.code : ''
      }
    } finally {
      if (isLatest()) loading.value = false
    }
  }
  function reset() {
    generation++
    data.value = null
    loading.value = false
    error.value = ''
    status.value = 0
    errorCode.value = ''
    void reload()
  }
  async function retry() {
    if (options.private && !session.user) await session.restoreSession()
    else await reload()
  }
  watch(
    [() => session.user?.id, () => session.authGeneration, () => options.key?.(), permitted],
    reset,
  )
  onMounted(reset)
  onBeforeUnmount(() => generation++)
  return {
    session,
    data,
    loading,
    error,
    status,
    errorCode,
    reviewer,
    permitted,
    capture,
    current,
    reload,
    retry,
  }
}
