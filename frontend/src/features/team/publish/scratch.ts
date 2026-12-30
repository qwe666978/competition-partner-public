import { defineStore } from 'pinia'
import { watch } from 'vue'
import { useSessionStore } from '../../../stores/session'
import type { RecruitmentForm } from '../recruitment/form'

export interface TeamInput {
  name: string
  goal: string
  capacity: number
  deadline: string
}
interface Content {
  create: TeamInput
  positions: RecruitmentForm
}

// 只保留当前标签页内的未确认输入。禁止把勾选、资格、令牌或幂等键带到下一次操作。
export const usePublishScratch = defineStore('publish-scratch', () => {
  const session = useSessionStore()
  const copies = new Map<string, { version: string; content: string }>()
  watch([() => session.user?.id, () => session.authGeneration], () => copies.clear(), {
    flush: 'sync',
  })

  function forget(kind: keyof Content, id: string) {
    copies.delete(kind + ':' + id)
  }
  function keep<K extends keyof Content>(kind: K, id: string, version: string, value: Content[K]) {
    if (!session.user || !version || !id) return
    const key = kind + ':' + id
    copies.delete(key)
    copies.set(key, { version, content: JSON.stringify(value) })
    if (copies.size > 10) copies.delete(copies.keys().next().value!)
  }
  // 先重新读取服务端并验证当前账号仍可编辑。只允许恢复同一工作版本的表单。
  function restore<K extends keyof Content>(
    kind: K,
    id: string,
    version: string,
  ): Content[K] | undefined {
    if (!session.user) return
    const entry = copies.get(kind + ':' + id)
    if (!entry) return
    if (entry.version !== version) {
      forget(kind, id)
      return
    }
    return JSON.parse(entry.content)
  }
  return { keep, restore, forget }
})
