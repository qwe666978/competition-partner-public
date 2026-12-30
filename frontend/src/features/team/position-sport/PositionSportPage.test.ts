import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { positionSportApi as api } from './api'
import { positionSettingsApi as catalog } from '../../user/sport-positions/api'
import { context as base, sport } from '../sport/testFixtures'
const context = {
  ...base,
  parentVersion: 1,
  parentSport: sport,
  draft: {
    teamId: '11',
    teamVersion: 1,
    reviewStatus: 'DRAFT',
    lifecycle: 'ACTIVE',
    positionId: '9',
    positionCode: 'DEV',
    title: '合成位置岗位',
    draftEnabled: true,
    sportPositionRequirement: {
      mode: 'UNKNOWN' as const,
      hardRequired: false,
      sport: null,
      positions: [],
    },
  },
}
import Page from './PositionSportPage.vue'
vi.mock('./api', () => ({ positionSportApi: { context: vi.fn(), save: vi.fn() } }))
vi.mock('../../user/sport-positions/api', () => ({
  positionSettingsApi: { catalog: vi.fn(), readIntent: vi.fn(), readConsent: vi.fn() },
}))
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(api.context).mockResolvedValue(structuredClone(context))
  vi.mocked(api.save).mockResolvedValue({ id: '11', version: 2, lifecycle: 'ACTIVE' })
  vi.mocked(catalog.catalog).mockResolvedValue({ items: [sport], page: 1, size: 20, total: 1 })
})
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))
async function setup(guest = false) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (!guest)
    session.user = {
      id: '1',
      email: 'synthetic@example.invalid',
      nickname: '合成',
      school: null,
      major: null,
      cityCode: null,
      bio: null,
      background: null,
      visibility: 'PRIVATE',
      discoverable: false,
      version: 0,
      emailVerified: false,
      roles: ['USER'],
    }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/test/:id/:code', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>其他页</p>' } },
    ],
  })
  await router.push('/test/11/DEV')
  const w = mount(Page, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session, router }
}

const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
async function submit(w: VueWrapper) {
  await w.get('form').trigger('submit')
  await flushPromises()
}
async function choose(w: VueWrapper) {
  await w.get('#position-sport-mode').setValue('ANY')
  await w.get('#position-sport-confirm').setValue(true)
}
it('游客不读取私有草稿或出现编辑表单', async () => {
  const { w } = await setup(true)
  expect(api.context).not.toHaveBeenCalled()
  expect(w.find('form').exists()).toBe(false)
})
it('保存明确确认且只向当前岗位发送要求', async () => {
  const { w } = await setup()
  await w.get('#position-sport-mode').setValue('ANY')
  await submit(w)
  expect(api.save).not.toHaveBeenCalled()
  await w.get('#position-sport-confirm').setValue(true)
  await submit(w)
  expect(api.save).toHaveBeenCalledWith(
    '11',
    'DEV',
    { expectedVersion: 1, mode: 'ANY', hardRequired: false, sportPositionIds: [] },
    expect.any(String),
  )
})
it('模式变更清除选择并重置确认', async () => {
  const { w } = await setup()
  await choose(w)
  await w.get('#position-sport-mode').setValue('SELECTED')
  expect(w.get('#position-sport-confirm').element).toHaveProperty('checked', false)
  await submit(w)
  expect(api.save).not.toHaveBeenCalled()
})
it.each([409, 429])('冲突或限流%s保留选择并阻止重复写', async (status) => {
  vi.mocked(api.save).mockRejectedValueOnce(
    new ApiError(status, { code: 'TEST', message: '合成冲突' }),
  )
  const { w } = await setup()
  await choose(w)
  await submit(w)
  expect(w.text()).toContain('当前选择已保留')
  expect(button(w, '保存岗位位置').attributes('disabled')).toBeDefined()
  await submit(w)
  expect(api.save).toHaveBeenCalledTimes(1)
})
it('未知保存结果仅恢复同键同正文', async () => {
  vi.mocked(api.save).mockRejectedValueOnce(new Error('合成丢失响应'))
  const { w } = await setup()
  await choose(w)
  await submit(w)
  expect(w.text()).toContain('保存结果尚未确认')
  const first = vi.mocked(api.save).mock.calls[0]
  await button(w, '恢复原请求回执').trigger('click')
  await flushPromises()
  expect(vi.mocked(api.save).mock.calls[1]).toEqual(first)
})
it.each([401, 403, 404])('保存失去权限%s即清空私有内容', async (status) => {
  vi.mocked(api.save).mockRejectedValueOnce(
    new ApiError(status, { code: 'TEST', message: '合成拒绝' }),
  )
  const { w } = await setup()
  await choose(w)
  await submit(w)
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('合成位置岗位')
})
it('父项目停用仍可明确清空原要求', async () => {
  const c = structuredClone(context)
  c.parentSport.enabled = false
  c.draft.sportPositionRequirement = {
    mode: 'ANY',
    hardRequired: false,
    sport,
    positions: [],
  } as never
  vi.mocked(api.context).mockResolvedValue(c)
  const { w } = await setup()
  expect(w.get('#position-sport-mode').attributes('disabled')).toBeUndefined()
  await w.get('#position-sport-mode').setValue('UNKNOWN')
  await w.get('#position-sport-confirm').setValue(true)
  await submit(w)
  expect(api.save).toHaveBeenCalledWith(
    '11',
    'DEV',
    { expectedVersion: 1, mode: 'UNKNOWN', hardRequired: false, sportPositionIds: [] },
    expect.any(String),
  )
})
it('读取版本不一致不得保存', async () => {
  const c = structuredClone(context)
  c.parentVersion = 2
  vi.mocked(api.context).mockResolvedValue(c)
  const { w } = await setup()
  expect(w.text()).toContain('读取版本不一致')
  expect(w.get('fieldset').attributes('disabled')).toBeDefined()
})
it('身份改变隐藏旧内容及丢弃迟到保存响应', async () => {
  let finish!: (v: { id: string; version: number; lifecycle: string }) => void
  vi.mocked(api.save).mockImplementationOnce(() => new Promise((r) => (finish = r)))
  const { w, session } = await setup()
  await choose(w)
  await w.get('form').trigger('submit')
  session.user = null
  await flushPromises()
  finish({ id: '11', version: 2, lifecycle: 'ACTIVE' })
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('岗位运动位置已保存')
})
