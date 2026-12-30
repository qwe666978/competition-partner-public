import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { useSessionStore } from '../../stores/session'
import { ApiError } from '../../api/http'
import { awardApi } from './award-api'
import { item } from './testFixtures'
import Page from './ExperienceAwardsPage.vue'
vi.mock('./award-api', () => ({ awardApi: { context: vi.fn(), add: vi.fn() } }))
const award = {
  awardId: '22222222-2222-4222-8222-222222222222',
  name: '合成私有奖项',
  levelText: '',
  awardedOn: null,
  sourceType: 'USER_CLAIM' as const,
  createdAt: '2026-11-22T00:00:00Z',
}
const view = { experienceId: item.id, version: 1, awards: [] }
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(awardApi.context).mockResolvedValue(structuredClone(view))
  vi.mocked(awardApi.add).mockResolvedValue({ ...view, version: 2, awards: [award] })
})
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))
async function setup(signedIn = true, historical = false) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (signedIn)
    session.user = {
      id: '1',
      email: 'synthetic@example.test',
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
      { path: '/test/:id/:version?', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>test</p>' } },
    ],
  })
  await router.push('/test/' + item.id + (historical ? '/1' : ''))
  const w = mount(Page, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session, router }
}
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
async function fill(w: VueWrapper) {
  await w.get('#award-name').setValue(' 合成私有奖项 ')
  await w.get('input[type=checkbox]').setValue(true)
}
async function submit(w: VueWrapper) {
  await w.get('form').trigger('submit')
  await flushPromises()
}
it('guest never reads private awards', async () => {
  const { w } = await setup(false)
  expect(awardApi.context).not.toHaveBeenCalled()
  expect(w.text()).toContain('登录后继续')
})
it('empty view is qualified and requires valid text and explicit confirmation', async () => {
  const { w } = await setup()
  expect(w.text()).toContain('不代表没有获奖经历')
  await submit(w)
  expect(awardApi.add).not.toHaveBeenCalled()
  await fill(w)
  await submit(w)
  expect(awardApi.add).toHaveBeenCalledWith(
    item.id,
    { expectedVersion: 1, name: award.name, levelText: '', awardedOn: null },
    expect.any(String),
    [],
  )
  expect(w.text()).toContain('生成第 2 版')
  expect(w.find('form').exists()).toBe(false)
})
it('editing a field revokes confirmation and invalid name cannot submit', async () => {
  const { w } = await setup()
  await fill(w)
  await w.get('#award-level').setValue('自述等级')
  expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', false)
  await w.get('#award-name').setValue('x'.repeat(101))
  await submit(w)
  expect(awardApi.add).not.toHaveBeenCalled()
  expect(w.text()).toContain('最多100字')
})
it.each([409, 429])(
  '%s retains text but blocks further writes until explicit discard and reread',
  async (status) => {
    vi.mocked(awardApi.add).mockRejectedValue(
      new ApiError(status, { code: 'CHANGED', message: '版本或容量已变化' }),
    )
    const { w } = await setup()
    await fill(w)
    await submit(w)
    expect(w.get('#award-name').element).toHaveProperty('value', ' 合成私有奖项 ')
    expect(w.text()).toContain('本页输入已保留')
    await submit(w)
    expect(awardApi.add).toHaveBeenCalledTimes(1)
    await button(w, '重新读取奖项').trigger('click')
    expect(w.text()).toContain('重新读取会放弃')
    await button(w, '确认放弃并重新读取').trigger('click')
    await flushPromises()
    expect(w.get('#award-name').element).toHaveProperty('value', '')
  },
)
it.each([0, 500, 502])(
  'unknown %s result retries identical body and original key without another addition',
  async (status) => {
    vi.mocked(awardApi.add).mockRejectedValueOnce(
      new ApiError(status, { code: 'UNKNOWN', message: '结果未知' }),
    )
    const { w } = await setup()
    await fill(w)
    await submit(w)
    const first = vi.mocked(awardApi.add).mock.calls[0]
    expect(w.get('fieldset').attributes('disabled')).toBeDefined()
    await button(w, '重试原奖项新增').trigger('click')
    await flushPromises()
    expect(vi.mocked(awardApi.add).mock.calls[1]).toEqual(first)
    expect(w.text()).toContain('奖项已保存')
  },
)
it('historical awards are read only and user text is escaped', async () => {
  vi.mocked(awardApi.context).mockResolvedValue({
    ...view,
    awards: [{ ...award, name: '<img src=x>' }],
  })
  const { w } = await setup(true, true)
  expect(w.text()).toContain('<img src=x>')
  expect(w.find('img').exists()).toBe(false)
  expect(w.find('form').exists()).toBe(false)
  expect(awardApi.context).toHaveBeenCalledWith(item.id, 1)
})
it.each([401, 403, 404])('write %s clears private list and input', async (status) => {
  vi.mocked(awardApi.context).mockResolvedValue({ ...view, awards: [award] })
  vi.mocked(awardApi.add).mockRejectedValue(
    new ApiError(status, { code: 'DENIED', message: '拒绝' }),
  )
  const { w } = await setup()
  await fill(w)
  await submit(w)
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain(award.name)
})
it('late save after account change cannot expose previous private award', async () => {
  let done!: (v: Awaited<ReturnType<typeof awardApi.add>>) => void
  vi.mocked(awardApi.add).mockReturnValue(new Promise((r) => (done = r)))
  const { w, session } = await setup()
  await fill(w)
  await w.get('form').trigger('submit')
  session.user = null
  await flushPromises()
  done({ ...view, version: 2, awards: [award] })
  await flushPromises()
  expect(w.text()).not.toContain(award.name)
  expect(w.text()).not.toContain('奖项已保存')
})
it('invalid historical version never calls the private API', async () => {
  const { w, router } = await setup()
  vi.mocked(awardApi.context).mockClear()
  await router.push('/test/' + item.id + '/0')
  await flushPromises()
  expect(awardApi.context).not.toHaveBeenCalled()
  expect(w.text()).toContain('请选择有效历史版本')
})
