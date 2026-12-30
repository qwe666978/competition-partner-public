import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { teamVenueApi as api } from './api'
import { venueSettingsApi as catalog } from '../../user/sport-venues/api'
import { context, selected, city, otherCity, venues } from './testFixtures'
import Page from './TeamVenuePage.vue'
vi.mock('./api', () => ({ teamVenueApi: { context: vi.fn(), save: vi.fn() } }))
vi.mock('../../user/sport-venues/api', () => ({
  venueSettingsApi: {
    cities: vi.fn(),
    catalog: vi.fn(),
    list: vi.fn(),
    read: vi.fn(),
    save: vi.fn(),
  },
}))
const wrappers: VueWrapper[] = []
const clone = () => structuredClone(context)
beforeEach(() => {
  vi.resetAllMocks()
  vi.spyOn(globalThis, 'confirm').mockReturnValue(true)
  vi.mocked(api.context).mockResolvedValue(clone())
  vi.mocked(api.save).mockResolvedValue({ id: '11', version: 2, lifecycle: 'ACTIVE' })
  vi.mocked(catalog.cities).mockResolvedValue({
    items: [city, otherCity],
    page: 1,
    size: 20,
    total: 2,
  })
  vi.mocked(catalog.catalog).mockResolvedValue({ items: venues, page: 1, size: 20, total: 6 })
})
afterEach(() => {
  wrappers.splice(0).forEach((w) => w.unmount())
  vi.restoreAllMocks()
})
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
      { path: '/test/:id', component: Page },
      { path: '/other', component: { template: '<p>其他页</p>' } },
      { path: '/account/teams/:id', component: { template: '<p>团队详情</p>' } },
    ],
  })
  await router.push('/test/11')
  const w = mount({ template: '<RouterView />' }, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session, router }
}
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
async function choose(w: VueWrapper) {
  await w.get('#team-venue-mode').setValue('SELECTED')
  await flushPromises()
  await button(w, '选择城市 合成城').trigger('click')
  await flushPromises()
  await w.get('input[value="201"]').setValue(true)
}
async function submit(w: VueWrapper) {
  await w.get('form').trigger('submit')
  await flushPromises()
}
it('guest has no draft or catalog requests and no form', async () => {
  const { w } = await setup(true)
  expect(api.context).not.toHaveBeenCalled()
  expect(catalog.cities).not.toHaveBeenCalled()
  expect(w.find('form').exists()).toBe(false)
})
it('reads unknown without selecting a city, writing, or reading personal preferences', async () => {
  const { w } = await setup()
  expect(w.get('#team-venue-mode').element).toHaveProperty('value', 'UNKNOWN')
  expect(catalog.cities).not.toHaveBeenCalled()
  expect(api.save).not.toHaveBeenCalled()
  expect(catalog.read).not.toHaveBeenCalled()
  expect(catalog.list).not.toHaveBeenCalled()
})
it('explicit city and venue require independent confirmation with an exact operation key', async () => {
  const { w } = await setup()
  await choose(w)
  await submit(w)
  expect(api.save).not.toHaveBeenCalled()
  await w.get('#team-venue-confirm').setValue(true)
  await submit(w)
  expect(api.save).toHaveBeenCalledExactlyOnceWith(
    '11',
    { expectedVersion: 1, mode: 'SELECTED', cityId: '101', venueIds: ['201'] },
    expect.any(String),
  )
  expect(catalog.read).not.toHaveBeenCalled()
  expect(catalog.save).not.toHaveBeenCalled()
})
it('limits five selections and does not fill a missing venue automatically', async () => {
  const { w } = await setup()
  await choose(w)
  for (const id of ['202', '203', '204', '205']) await w.get(`input[value="${id}"]`).setValue(true)
  expect(w.get('input[value="206"]').attributes('disabled')).toBeDefined()
  expect(w.text()).toContain('本次已选场地（5/5）')
  await button(w, '移除 合成场地0').trigger('click')
  expect(w.get('input[value="206"]').attributes('disabled')).toBeUndefined()
  expect(w.get('#team-venue-confirm').element).toHaveProperty('checked', false)
})
it('changing city can be cancelled and accepted city requires fresh same-city choices', async () => {
  const { w } = await setup()
  await choose(w)
  await w.get('#team-venue-confirm').setValue(true)
  vi.mocked(globalThis.confirm).mockReturnValueOnce(false)
  await button(w, '选择城市 合成第二城').trigger('click')
  expect(w.text()).toContain('本次城市：合成地区 · 合成城')
  await button(w, '选择城市 合成第二城').trigger('click')
  await flushPromises()
  expect(w.get('[aria-label="本次已选团队场地"]').findAll('li')).toHaveLength(0)
  expect(w.get('#team-venue-confirm').element).toHaveProperty('checked', false)
  expect(button(w, '保存团队场地').attributes('disabled')).toBeDefined()
  expect(api.save).not.toHaveBeenCalled()
})
it('stopped saved city is readable and can only be cleared with confirmation', async () => {
  const c = clone()
  c.draft.sportVenueRequirement = { ...selected, city: { ...city, enabled: false } }
  vi.mocked(api.context).mockResolvedValue(c)
  vi.mocked(catalog.catalog).mockRejectedValue(
    new ApiError(404, { code: 'NOT_FOUND', message: '不可用' }),
  )
  const { w } = await setup()
  expect(w.text()).toContain('城市已停用')
  expect(w.get('[aria-label="已保存团队场地"]').text()).toContain('合成场地0')
  await w.get('#team-venue-mode').setValue('UNKNOWN')
  await flushPromises()
  await w.get('#team-venue-confirm').setValue(true)
  await submit(w)
  expect(api.save).toHaveBeenCalledWith(
    '11',
    { expectedVersion: 1, mode: 'UNKNOWN', cityId: null, venueIds: [] },
    expect.any(String),
  )
})
it('stopped saved venue remains removable and is not saved as an empty selection', async () => {
  const c = clone()
  c.draft.sportVenueRequirement = { ...selected, venues: [{ ...venues[0]!, enabled: false }] }
  vi.mocked(api.context).mockResolvedValue(c)
  vi.mocked(catalog.catalog).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  const { w } = await setup()
  expect(w.text()).toContain('（已停用）')
  await button(w, '移除 合成场地0').trigger('click')
  expect(button(w, '保存团队场地').attributes('disabled')).toBeDefined()
})
it('empty search preserves current choices and does not auto-save', async () => {
  const { w } = await setup()
  await choose(w)
  vi.mocked(catalog.catalog).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  await w.get('#team-venue-search').setValue('无匹配')
  await button(w, '查找场地').trigger('click')
  await flushPromises()
  expect(w.text()).toContain('没有匹配的启用场地')
  expect(w.get('[aria-label="本次已选团队场地"]').text()).toContain('合成场地0')
  expect(api.save).not.toHaveBeenCalled()
})
it('city and venue catalog pagination use bounded independent queries', async () => {
  vi.mocked(catalog.cities).mockResolvedValue({ items: [city], page: 1, size: 20, total: 21 })
  vi.mocked(catalog.catalog).mockResolvedValue({
    items: [venues[0]!],
    page: 1,
    size: 20,
    total: 21,
  })
  const { w } = await setup()
  await choose(w)
  await button(w, '下一页城市').trigger('click')
  await flushPromises()
  expect(catalog.cities).toHaveBeenLastCalledWith(2, '')
  await button(w, '下一页场地').trigger('click')
  await flushPromises()
  expect(catalog.catalog).toHaveBeenLastCalledWith('101', 2, '')
  expect(w.get('[aria-label="本次已选团队场地"]').findAll('li')).toHaveLength(1)
})
it.each([401, 403, 404])('private save denial hides all private draft fields %i', async (code) => {
  const { w } = await setup()
  await choose(w)
  vi.mocked(api.save).mockRejectedValue(new ApiError(code, { code: 'DENIED', message: '无权' }))
  await w.get('#team-venue-confirm').setValue(true)
  await submit(w)
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('已保存要求')
})
it.each([409, 429])(
  'conflict or rate limit preserves choices but blocks further writes %i',
  async (code) => {
    const { w } = await setup()
    await choose(w)
    vi.mocked(api.save).mockRejectedValue(
      new ApiError(code, { code: 'CHANGED', message: '已变化' }),
    )
    await w.get('#team-venue-confirm').setValue(true)
    await submit(w)
    await submit(w)
    expect(api.save).toHaveBeenCalledTimes(1)
    expect(w.get('[aria-label="本次已选团队场地"]').text()).toContain('合成场地0')
    expect(button(w, '保存团队场地').attributes('disabled')).toBeDefined()
    await button(w, '重新读取团队场地').trigger('click')
    expect(w.text()).toContain('重新读取会放弃')
    await button(w, '保留本页选择').trigger('click')
    expect(w.get('[aria-label="本次已选团队场地"]').text()).toContain('合成场地0')
  },
)
it('unknown network result only replays the frozen body and key after explicit action', async () => {
  const { w } = await setup()
  await choose(w)
  vi.mocked(api.save).mockRejectedValueOnce(new Error('连接中断'))
  await w.get('#team-venue-confirm').setValue(true)
  await submit(w)
  expect(w.text()).toContain('保存结果尚未确认')
  expect(api.save).toHaveBeenCalledTimes(1)
  const first = vi.mocked(api.save).mock.calls[0]
  await button(w, '恢复原请求回执').trigger('click')
  await flushPromises()
  expect(vi.mocked(api.save).mock.calls[1]).toEqual(first)
})
it('unknown result can be discarded and reread without a fake success receipt', async () => {
  const { w } = await setup()
  await choose(w)
  vi.mocked(api.save).mockRejectedValueOnce(new Error('网络'))
  await w.get('#team-venue-confirm').setValue(true)
  await submit(w)
  await button(w, '重新读取团队场地').trigger('click')
  await button(w, '确认放弃并重新读取').trigger('click')
  await flushPromises()
  expect(api.save).toHaveBeenCalledTimes(1)
  expect(w.text()).toContain('重读不等于恢复上次保存回执')
  expect(w.text()).not.toContain('团队场地已保存。')
})
it('save in flight prevents duplicate submission and route leave', async () => {
  let resolve!: (v: { id: string; version: number; lifecycle: string }) => void
  const { w, router } = await setup()
  await choose(w)
  vi.mocked(api.save).mockImplementation(
    () =>
      new Promise((r) => {
        resolve = r
      }),
  )
  await w.get('#team-venue-confirm').setValue(true)
  await submit(w)
  await submit(w)
  await router.push('/other')
  expect(router.currentRoute.value.path).toBe('/test/11')
  expect(api.save).toHaveBeenCalledTimes(1)
  resolve({ id: '11', version: 2, lifecycle: 'ACTIVE' })
  await flushPromises()
})
it('cancelled route leave and parameter switch retain unsaved choices', async () => {
  const { w, router } = await setup()
  await choose(w)
  vi.mocked(globalThis.confirm).mockReturnValue(false)
  await router.push('/other')
  expect(router.currentRoute.value.path).toBe('/test/11')
  await router.push('/test/12')
  expect(router.currentRoute.value.path).toBe('/test/11')
  expect(w.get('[aria-label="本次已选团队场地"]').text()).toContain('合成场地0')
})
it('late old identity save result cannot report success or repopulate another session', async () => {
  let resolve!: (v: { id: string; version: number; lifecycle: string }) => void
  const { w, session } = await setup()
  await choose(w)
  vi.mocked(api.save).mockImplementation(
    () =>
      new Promise((r) => {
        resolve = r
      }),
  )
  await w.get('#team-venue-confirm').setValue(true)
  await submit(w)
  session.user = null
  session.authGeneration++
  await flushPromises()
  resolve({ id: '11', version: 2, lifecycle: 'ACTIVE' })
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('团队场地已保存')
})
it.each(['PENDING', 'APPROVED'])('non-draft review state cannot edit %s', async (state) => {
  const c = clone()
  c.team.reviewStatus = state
  c.draft.reviewStatus = state
  vi.mocked(api.context).mockResolvedValue(c)
  const { w } = await setup()
  expect(button(w, '保存团队场地').attributes('disabled')).toBeDefined()
  expect(api.save).not.toHaveBeenCalled()
})
it('inconsistent team version blocks saving and shows reload guidance', async () => {
  const c = clone()
  c.team.version = 2
  vi.mocked(api.context).mockResolvedValue(c)
  const { w } = await setup()
  expect(w.text()).toContain('两次读取的团队版本或状态不一致')
  expect(button(w, '保存团队场地').attributes('disabled')).toBeDefined()
})
it('non-sports domain can clear a legacy choice but cannot select venues', async () => {
  const c = clone()
  c.draft.sportVenueRequirement = selected
  if (c.source) c.source.content.categoryCode = 'TECHNOLOGY'
  vi.mocked(api.context).mockResolvedValue(c)
  const { w } = await setup()
  await w.get('#team-venue-mode').setValue('UNKNOWN')
  await flushPromises()
  await w.get('#team-venue-confirm').setValue(true)
  expect(button(w, '保存团队场地').attributes('disabled')).toBeUndefined()
})
it('loading failure offers retry and never renders a private editor', async () => {
  vi.mocked(api.context).mockRejectedValue(
    new ApiError(500, { code: 'FAILED', message: '无法读取' }),
  )
  const { w } = await setup()
  expect(w.text()).toContain('无法读取')
  expect(w.find('form').exists()).toBe(false)
})
