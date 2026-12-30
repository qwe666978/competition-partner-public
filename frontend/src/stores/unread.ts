import { defineStore } from 'pinia'
import { ref, watch } from 'vue'
import { useSessionStore } from './session'
import { http } from '../api/http'

export const useUnreadStore = defineStore('notification-unread', () => {
  const session = useSessionStore()
  const count = ref<number>()
  let revision = 0
  let lastRead = 0

  watch(
    [() => session.user?.id, () => session.authGeneration],
    () => {
      revision++
      count.value = undefined
      lastRead = 0
    },
    { flush: 'sync' },
  )

  function update(value: number) {
    if (!session.user) return
    revision++
    count.value = Number.isSafeInteger(value) && value >= 0 ? value : undefined
    lastRead = Date.now()
  }

  // 在切页、重新聚焦时按需刷新。已读后的通知列表比先发出的请求更可靠。
  async function refresh(force = false) {
    if (!session.user || (!force && lastRead && Date.now() - lastRead < 30000)) return
    lastRead = Date.now()
    const ticket = ++revision
    try {
      const result = await http.get<{ data: number }>('/notifications/unread-count')
      if (ticket === revision) update(result.data.data)
    } catch {
      if (ticket === revision) count.value = undefined
    }
  }

  return { count, update, refresh }
})
