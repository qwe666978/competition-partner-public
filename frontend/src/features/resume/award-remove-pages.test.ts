import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { useSessionStore } from '../../stores/session'
import { ApiError } from '../../api/http'
import { awardApi } from './award-api'
import { item } from './testFixtures'
import Page from './ExperienceAwardRemovePage.vue'
vi.mock('./award-api', () => ({ awardApi: { editContext: vi.fn(), remove: vi.fn() } }))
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
  vi.mocked(awardApi.editContext).mockResolvedValue({
    view: { ...view, version: 2, awards: [award] },
    selected: { ...award },
  })
  vi.mocked(awardApi.remove).mockResolvedValue({
    ...view,
    version: 3,
    awards: [],
  })
})
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))
async function setup(signedIn = true) {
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
      { path: '/test/:id/:awardId', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>test</p>' } },
    ],
  })
  await router.push('/test/' + item.id + '/' + award.awardId)
  const w = mount(Page, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session, router }
}
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
async function confirm(w: VueWrapper) {
  await w.get('input[type=checkbox]').setValue(true)
}
async function submit(w: VueWrapper) {
  await w.get('form').trigger('submit')
  await flushPromises()
}
it('guest never reads private removal context', async () => {
  const { w } = await setup(false)
  expect(awardApi.editContext).not.toHaveBeenCalled()
  expect(w.text()).toContain('登录后继续')
})
it('requires explicit confirmation and sends exact target version and prior list', async () => {
  const { w } = await setup()
  expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', false)
  expect(w.text()).toContain('这不是物理删除、账号注销或隐私清除')
  await submit(w)
  expect(awardApi.remove).not.toHaveBeenCalled()
  await confirm(w)
  await submit(w)
  expect(awardApi.remove).toHaveBeenCalledWith(
    item.id,
    award.awardId,
    { expectedVersion: 2 },
    expect.any(String),
    [award],
  )
  expect(w.text()).toContain('已从第 3 版移除该奖项。旧私有历史保留。')
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain(award.name)
  expect(w.get('a[href$="/history/2/awards"]').text()).toBe('查看移除前的历史奖项')
})
it.each([409, 429])(
  '%s blocks a second write until explicit reread and new confirmation',
  async (status) => {
    vi.mocked(awardApi.remove).mockRejectedValue(
      new ApiError(status, { code: 'CHANGED', message: '变化' }),
    )
    const { w } = await setup()
    await confirm(w)
    await submit(w)
    await submit(w)
    expect(awardApi.remove).toHaveBeenCalledTimes(1)
    await button(w, '重新读取移除目标').trigger('click')
    expect(awardApi.editContext).toHaveBeenCalledTimes(1)
    await button(w, '确认放弃并重新读取').trigger('click')
    await flushPromises()
    expect(awardApi.editContext).toHaveBeenCalledTimes(2)
    expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', false)
  },
)
it.each([0, 500, 502])(
  'unknown %s freezes target version and original key for manual retry',
  async (status) => {
    vi.mocked(awardApi.remove).mockRejectedValueOnce(
      new ApiError(status, { code: 'UNKNOWN', message: '未知' }),
    )
    const { w } = await setup()
    await confirm(w)
    await submit(w)
    const first = vi.mocked(awardApi.remove).mock.calls[0]
    await submit(w)
    expect(awardApi.remove).toHaveBeenCalledTimes(1)
    await button(w, '重试原奖项移除').trigger('click')
    await flushPromises()
    expect(vi.mocked(awardApi.remove).mock.calls[1]).toEqual(first)
  },
)
it.each([401, 403, 404])('write %s clears private target and controls', async (status) => {
  vi.mocked(awardApi.remove).mockRejectedValue(
    new ApiError(status, { code: 'DENIED', message: '拒绝' }),
  )
  const { w } = await setup()
  await confirm(w)
  await submit(w)
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain(award.name)
})
it('cancelling reread retains confirmation without writing', async () => {
  const { w } = await setup()
  await confirm(w)
  await button(w, '重新读取移除目标').trigger('click')
  await button(w, '保留本页确认').trigger('click')
  expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', true)
  expect(awardApi.editContext).toHaveBeenCalledTimes(1)
  expect(awardApi.remove).not.toHaveBeenCalled()
})
it('logout discards late result and target', async () => {
  let done!: (v: Awaited<ReturnType<typeof awardApi.remove>>) => void
  vi.mocked(awardApi.remove).mockReturnValue(new Promise((r) => (done = r)))
  const { w, session } = await setup()
  await confirm(w)
  await w.get('form').trigger('submit')
  session.user = null
  await flushPromises()
  done({ ...view, version: 3, awards: [] })
  await flushPromises()
  expect(w.text()).not.toContain(award.name)
  expect(w.text()).not.toContain('已从第 3 版移除')
})
