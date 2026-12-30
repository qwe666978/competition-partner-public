import { defineStore } from 'pinia'
import { ref, watch } from 'vue'
import { http, errorMessage } from '../../api/http'
import { readData, writeData } from '../../api/workspace'
import { useSessionStore } from '../../stores/session'
import { useUnreadStore } from '../../stores/unread'

export type Choices = { deadline: boolean; matching: boolean; review: boolean }
export interface Settings extends Choices {
  version: number
  lastCheckedAt: string | null
  nextCheckAt: string | null
  due: boolean
}
export interface Result {
  settings: Settings
  created: number
  matchingIncomplete: boolean
}
const path = '/me/reminders'

export const useReminders = defineStore('personal-reminders', () => {
  const session = useSessionStore()
  const unread = useUnreadStore()
  const settings = ref<Settings>(),
    busy = ref(false),
    error = ref(''),
    feedback = ref('')
  const inboxChange = ref(0)
  let generation = 0,
    lastRefresh = 0
  watch(
    [() => session.user?.id, () => session.authGeneration],
    () => {
      generation++
      settings.value = undefined
      lastRefresh = 0
      error.value = ''
      feedback.value = ''
      busy.value = false
    },
    { flush: 'sync' },
  )
  async function check(latest: Settings, request: number) {
    if (!latest.due || !(latest.deadline || latest.matching || latest.review)) return
    const result = await writeData<Result>(path + '/check', { expectedVersion: latest.version })
    if (generation !== request) return
    settings.value = result.settings
    if (result.created > 0) {
      inboxChange.value++
      void unread.refresh(true)
      feedback.value = '新增 ' + result.created + ' 条站内提醒。'
    }
    if (result.matchingIncomplete)
      feedback.value += '部分匹配范围过大、读取受限或无法使用，可前往推荐页手动查询。'
  }
  async function refresh(force = false) {
    if (!session.user || busy.value || (!force && lastRefresh && Date.now() - lastRefresh < 300000))
      return
    const request = ++generation
    busy.value = true
    error.value = ''
    feedback.value = ''
    lastRefresh = Date.now()
    try {
      const latest = await readData<Settings>(path)
      if (request !== generation) return
      settings.value = latest
      await check(latest, request)
    } catch (cause) {
      if (request === generation) error.value = errorMessage(cause)
    } finally {
      if (request === generation) busy.value = false
    }
  }
  async function save(input: Choices, version: number) {
    if (!session.user || busy.value || settings.value?.version !== version) return
    const request = ++generation
    busy.value = true
    error.value = ''
    feedback.value = ''
    let saved = false
    try {
      const result = await http.put<{ data: Settings }>(path, {
        ...input,
        expectedVersion: version,
        confirmed: true,
      })
      if (request !== generation) return
      settings.value = result.data.data
      feedback.value = '已保存提醒设置。'
      saved = true
      lastRefresh = Date.now()
      await check(result.data.data, request)
    } catch (cause) {
      if (request === generation)
        error.value = (saved ? '设置已保存，本次检查未完成。' : '') + errorMessage(cause)
    } finally {
      if (request === generation) busy.value = false
    }
  }
  return { settings, busy, error, feedback, inboxChange, refresh, save }
})
