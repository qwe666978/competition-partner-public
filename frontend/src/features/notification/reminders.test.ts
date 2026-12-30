import { expect, vi, beforeEach, test, afterEach } from 'vitest'
import { setActivePinia, createPinia } from 'pinia'
import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import { http } from '../../api/http'
import { useSessionStore } from '../../stores/session'
import { useReminders } from './reminders'
import RemindersPage from './RemindersPage.vue'
import { notificationTarget } from '../competition/moderation/actionKeys'
const off = {
  deadline: false,
  matching: false,
  review: false,
  version: 0,
  lastCheckedAt: null,
  nextCheckAt: null,
  due: false,
}
const on = { ...off, matching: true, version: 1, due: true }
const checked = {
  ...on,
  due: false,
  lastCheckedAt: '2026-12-27T00:00:00Z',
  nextCheckAt: '2026-12-27T00:15:00Z',
}
beforeEach(() => {
  setActivePinia(createPinia())
  useSessionStore().$patch({ user: { id: '42', roles: ['USER'] } })
})
afterEach(() => vi.restoreAllMocks())
test('默认关闭时无写，切页短时间不重复读取。用户开启后立即检查并通知收件箱', async () => {
  const store = useReminders()
  const get = vi.spyOn(http, 'get').mockResolvedValue({ data: { data: off } })
  const save = vi.spyOn(http, 'put').mockResolvedValue({ data: { data: on } })
  const post = vi.spyOn(http, 'post').mockResolvedValue({
    data: { data: { settings: checked, created: 2, matchingIncomplete: false } },
  })
  const w = mount(RemindersPage, { global: { stubs: { RouterLink: RouterLinkStub } } })
  await flushPromises()
  await store.refresh()
  expect(get).toHaveBeenCalledTimes(1)
  expect(save).not.toHaveBeenCalled()
  expect(post).not.toHaveBeenCalled()
  const controls = w.findAll('input')
  expect(controls).toHaveLength(3)
  expect(controls.every((c) => !c.element.checked)).toBe(true)
  await controls[1]!.setValue(true)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(save).toHaveBeenCalledWith('/me/reminders', {
    deadline: false,
    matching: true,
    review: false,
    expectedVersion: 0,
    confirmed: true,
  })
  expect(post).toHaveBeenCalledWith('/me/reminders/check', { expectedVersion: 1 })
  expect(w.text()).toContain('新增 2 条')
  expect(store.inboxChange).toBe(1)
  w.unmount()
})
test('账号切换后丢弃旧设置，不继续提交检查', async () => {
  const store = useReminders()
  let resolve!: () => void
  const delay = new Promise<void>((done) => {
    resolve = done
  })
  vi.spyOn(http, 'get').mockImplementation(async () => {
    await delay
    return { data: { data: on } }
  })
  const post = vi.spyOn(http, 'post')
  const first = store.refresh()
  useSessionStore().$patch({ user: { id: '13', roles: ['USER'] }, authGeneration: 3 })
  resolve()
  await first
  expect(store.settings).toBeUndefined()
  expect(store.busy).toBe(false)
  expect(post).not.toHaveBeenCalled()
})
test('设置保存和检查分开报告，检查失败不会提示设置失败', async () => {
  const store = useReminders()
  vi.spyOn(http, 'get').mockResolvedValue({ data: { data: off } })
  vi.spyOn(http, 'put').mockResolvedValue({ data: { data: on } })
  vi.spyOn(http, 'post').mockRejectedValue(new Error('网络异常'))
  await store.refresh()
  await store.save({ deadline: false, matching: true, review: false }, 0)
  expect(store.error).toContain('设置已保存')
  expect(store.settings?.matching).toBe(true)
})
test('提醒只允许站内真实路由和精确参数', () => {
  for (const path of [
    '/account/recommendations?categoryCode=ESPORTS&scopeId=21',
    '/account/recommendations?categoryCode=ARTS&scopeId=1',
    '/account/teams/9/reviews/8/eligibility',
    '/competitions/123',
  ]) {
    expect(notificationTarget(path)).toBe(path)
    for (const bad of [
      '/' + path,
      path + '#x',
      path + '&next=/auth',
      path + '\r\n',
      path + '/',
      path + '?x=1',
      'https://invalid.test' + path,
    ])
      expect(notificationTarget(bad)).toBeNull()
  }
  for (const bad of [
    '/competitions/01',
    '/account/teams/0/reviews/8/eligibility',
    '/account/recommendations?categoryCode=INVALID&scopeId=1',
    '/competitions/9007199254740992',
  ])
    expect(notificationTarget(bad)).toBeNull()
})
