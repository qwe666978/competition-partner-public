import { mount, RouterLinkStub, flushPromises } from '@vue/test-utils'
import { vi, afterEach, beforeEach, expect, test } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { useSessionStore } from '../../stores/session'
import { esportsEnabled } from '../release/features'
import { http } from '../../api/http'
import { isId, validReference } from './reports'
import ReportsPage from './ReportsPage.vue'
import ReportQueuePage from './ReportQueuePage.vue'
import OverviewPage from './OverviewPage.vue'
const global = { stubs: { RouterLink: RouterLinkStub } }
vi.mock('vue-router', async (original) => ({
  ...(await original<typeof import('vue-router')>()),
  useRoute: () => ({
    query: { kind: 'REVIEW', reference: '32', teamId: '14' },
    fullPath: '/account/reports',
  }),
}))
beforeEach(() => {
  setActivePinia(createPinia())
  useSessionStore().$patch({ user: { id: '7', roles: ['USER'] } })
})
afterEach(() => vi.restoreAllMocks())
test('编号严格识别，有效公开标识不通过数字转换', () => {
  expect(validReference('PUBLIC_RESUME', '81aa8dc4-077e-41dc-9249-d8209b6fc1a9')).toBe(true)
  for (const s of ['0', '01', '1.2', '5e2', '9223372036854775808', '-12'])
    expect(isId(s)).toBe(false)
  expect(isId('9223372036854775807')).toBe(true)
})
test('对象预填，改动重签，失败时同内容重试复用键，退出清空私有输入', async () => {
  vi.spyOn(http, 'get').mockResolvedValue({ data: { data: [] } })
  const submit = vi
    .spyOn(http, 'request')
    .mockRejectedValueOnce(new Error('网络异常'))
    .mockResolvedValue({})
  const w = mount(ReportsPage, { global })
  await flushPromises()
  const reason = w.get('textarea'),
    agree = w.get('[type=checkbox]')
  await reason.setValue('第一稿')
  await agree.setValue(true)
  await reason.setValue('第二稿')
  await w.get('form').trigger('submit')
  expect(submit).not.toHaveBeenCalled()
  await agree.setValue(true)
  for (let i = 0; i < 2; i++) {
    await w.get('form').trigger('submit')
    await flushPromises()
  }
  expect(submit).toHaveBeenCalledTimes(2)
  expect(submit.mock.calls[0]![0].data).toEqual({
    kind: 'REVIEW',
    reference: '32',
    teamId: '14',
    confirmed: true,
    reason: '第二稿',
  })
  expect(submit.mock.calls[0]![0].headers).toEqual(submit.mock.calls[1]![0].headers)
  expect((reason.element as HTMLTextAreaElement).value).toBe('')
  await reason.setValue('私有文本')
  useSessionStore().$patch({ user: null, authGeneration: 2 })
  await flushPromises()
  expect(w.find('textarea').exists()).toBe(false)
  w.unmount()
})
test('普通账号不读取审核数据，审核员不读取管理员概览与审计', async () => {
  const get = vi.spyOn(http, 'get').mockResolvedValue({ data: { data: [] } })
  const queue = mount(ReportQueuePage, { global }),
    overview = mount(OverviewPage, { global })
  await flushPromises()
  expect(get).not.toHaveBeenCalled()
  useSessionStore().$patch({ user: { id: '3', roles: ['MODERATOR'] }, authGeneration: 1 })
  await flushPromises()
  expect(get.mock.calls.map((x) => x[0])).toEqual(['/admin/reports'])
  expect(overview.text()).toContain('举报处理')
  expect(overview.text()).not.toContain('账号申请')
  queue.unmount()
  overview.unmount()
})
test('管理员工作台只在后端明确启用电竞时显示电竞词典', async () => {
  useSessionStore().$patch({ user: { id: '2', roles: ['ADMIN'] } })
  vi.spyOn(http, 'get').mockResolvedValue({ data: { data: [] } })
  esportsEnabled.value = false
  const w = mount(OverviewPage, { global })
  try {
    await flushPromises()
    expect(w.text()).toContain('运动与位置')
    expect(w.text()).not.toContain('电竞游戏与赛季')
    esportsEnabled.value = true
    await flushPromises()
    expect(w.text()).toContain('电竞游戏与赛季')
    esportsEnabled.value = false
    await flushPromises()
    expect(w.text()).not.toContain('电竞游戏与赛季')
  } finally {
    esportsEnabled.value = false
    w.unmount()
  }
})
test('先领取再展开，结案不回读已关闭的举报详情', async () => {
  useSessionStore().$patch({ user: { id: '3', roles: ['MODERATOR'] } })
  const base = { id: 'ticket-22', kind: 'COMPETITION', createdAt: '2026-01-01T00:00:00Z' }
  const get = vi.spyOn(http, 'get').mockImplementation(async (path, options) => ({
    data: {
      data: path.endsWith('ticket-22')
        ? { ...base, reason: '私有文字', reference: '2' }
        : (options?.params as { mine?: boolean } | undefined)?.mine
          ? []
          : [base],
    },
  }))
  const write = vi.spyOn(http, 'request').mockResolvedValue({})
  vi.spyOn(globalThis, 'confirm').mockReturnValue(true)
  const w = mount(ReportQueuePage, { global })
  await flushPromises()
  expect(w.text()).not.toContain('私有文字')
  await w
    .findAll('button')
    .find((b) => b.text() === '独立领取')!
    .trigger('click')
  await flushPromises()
  expect(w.text()).toContain('私有文字')
  await w.get('[type=radio]').setValue(true)
  await w.get('textarea').setValue('已处理')
  await w.get('[type=checkbox]').setValue(true)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(write).toHaveBeenCalledTimes(2)
  expect(get.mock.calls.filter((x) => x[0].endsWith('ticket-22'))).toHaveLength(1)
  expect(w.text()).not.toContain('私有文字')
  w.unmount()
})
