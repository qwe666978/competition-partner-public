import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, expect, it, vi } from 'vitest'
import { useSessionStore } from './session'
import { useUnreadStore } from './unread'
import { http } from '../api/http'
import type { UserProfile } from '../features/auth/types'
vi.mock('../api/http', () => ({ http: { get: vi.fn() } }))

beforeEach(() => {
  setActivePinia(createPinia())
  vi.resetAllMocks()
})
it('does not fetch for visitors or request the notification body to update the header', async () => {
  const store = useUnreadStore()
  await store.refresh()
  expect(http.get).not.toHaveBeenCalled()
  useSessionStore().user = { id: '1' } as UserProfile
  vi.mocked(http.get).mockResolvedValue({ data: { data: 3 } })
  await store.refresh()
  await store.refresh()
  expect(http.get).toHaveBeenCalledTimes(1)
  expect(http.get).toHaveBeenCalledWith('/notifications/unread-count')
  expect(store.count).toBe(3)
})
it('discards a late header response after the user marked a notification as read', async () => {
  const store = useUnreadStore()
  useSessionStore().user = { id: '1' } as UserProfile
  vi.mocked(http.get).mockResolvedValue({ data: { data: 3 } })
  const request = store.refresh()
  store.update(2)
  await request
  expect(store.count).toBe(2)
})
it('never carries a count or in-flight response to a different account', async () => {
  const store = useUnreadStore(),
    session = useSessionStore()
  session.user = { id: '1' } as UserProfile
  vi.mocked(http.get).mockResolvedValue({ data: { data: 3 } })
  const request = store.refresh()
  session.user = { id: '2' } as UserProfile
  await request
  expect(store.count).toBeUndefined()
  store.update(2)
  session.authGeneration++
  expect(store.count).toBeUndefined()
  vi.mocked(http.get).mockRejectedValueOnce(new Error())
  await store.refresh()
  expect(store.count).toBeUndefined()
})
