import { defineStore } from 'pinia'
import { watch } from 'vue'
import { useSessionStore } from '../../../stores/session'

interface Selection {
  teamId: string
  target: string
  position: string
  version: number
}

// 从推荐卡片跳转时只传递一次。候选人编号不进入地址栏、浏览器历史或持久存储。
export const useInvitationSelection = defineStore('invitation-selection', () => {
  const session = useSessionStore()
  let pending: Selection | undefined
  function clear() {
    pending = undefined
  }
  watch([() => session.user?.id, () => session.authGeneration], clear, { flush: 'sync' })

  function choose(selection: Selection) {
    clear()
    if (session.user && selection.target !== session.user.id) pending = { ...selection }
  }
  function take(teamId: string) {
    const value = pending
    clear()
    return value?.teamId === teamId ? value : undefined
  }
  return { choose, take, clear }
})
