import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { useSessionStore } from '../../stores/session'
import { ApiError } from '../../api/http'
import { awardApi } from './award-api'
import { item } from './testFixtures'
import Page from './ExperienceAwardEditPage.vue'
vi.mock('./award-api', () => ({ awardApi: { editContext: vi.fn(), update: vi.fn() } }))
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
  vi.mocked(awardApi.update).mockResolvedValue({
    ...view,
    version: 3,
    awards: [{ ...award, name: '修订名称' }],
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
async function fill(w: VueWrapper) {
  await w.get('#award-name').setValue('修订名称')
  await w.get('input[type=checkbox]').setValue(true)
}
async function submit(w: VueWrapper) {
  await w.get('form').trigger('submit')
  await flushPromises()
}
it('guest never reads private edit context', async () => {
  const { w } = await setup(false)
  expect(awardApi.editContext).not.toHaveBeenCalled()
  expect(w.text()).toContain('登录后继续')
})
it('prefills target and requires changed values and explicit confirmation', async () => {
  const { w } = await setup()
  expect(w.get('#award-name').element).toHaveProperty('value', award.name)
  await submit(w)
  expect(awardApi.update).not.toHaveBeenCalled()
  await fill(w)
  await submit(w)
  expect(awardApi.update).toHaveBeenCalledWith(
    item.id,
    award.awardId,
    { expectedVersion: 2, name: '修订名称', levelText: '', awardedOn: null },
    expect.any(String),
    [award],
  )
  expect(w.text()).toContain('生成第 3 版')
  expect(w.find('form').exists()).toBe(false)
})
it.each([409, 429])('%s retains edits and requires explicit discard', async (status) => {
  vi.mocked(awardApi.update).mockRejectedValue(
    new ApiError(status, { code: 'CHANGED', message: '变化' }),
  )
  const { w } = await setup()
  await fill(w)
  await submit(w)
  expect(w.get('#award-name').element).toHaveProperty('value', '修订名称')
  await submit(w)
  expect(awardApi.update).toHaveBeenCalledTimes(1)
  await button(w, '重新读取当前奖项').trigger('click')
  await button(w, '确认放弃并重新读取').trigger('click')
  await flushPromises()
  expect(w.get('#award-name').element).toHaveProperty('value', award.name)
})
it.each([0, 500, 502])('unknown %s freezes target, body and original key', async (status) => {
  vi.mocked(awardApi.update).mockRejectedValueOnce(
    new ApiError(status, { code: 'UNKNOWN', message: '未知' }),
  )
  const { w } = await setup()
  await fill(w)
  await submit(w)
  const first = vi.mocked(awardApi.update).mock.calls[0]
  await button(w, '重试原奖项修改').trigger('click')
  await flushPromises()
  expect(vi.mocked(awardApi.update).mock.calls[1]).toEqual(first)
})
it.each([401, 403, 404])('write %s removes private input and snapshot', async (status) => {
  vi.mocked(awardApi.update).mockRejectedValue(
    new ApiError(status, { code: 'DENIED', message: '拒绝' }),
  )
  const { w } = await setup()
  await fill(w)
  await submit(w)
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain(award.name)
})
it('field change cancels confirmation and invalid text cannot save', async () => {
  const { w } = await setup()
  await fill(w)
  await w.get('#award-level').setValue('新的说明')
  expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', false)
  await w.get('#award-name').setValue('x'.repeat(101))
  await submit(w)
  expect(awardApi.update).not.toHaveBeenCalled()
})
it('late result after logout cannot expose previous account award', async () => {
  let done!: (v: Awaited<ReturnType<typeof awardApi.update>>) => void
  vi.mocked(awardApi.update).mockReturnValue(new Promise((r) => (done = r)))
  const { w, session } = await setup()
  await fill(w)
  await w.get('form').trigger('submit')
  session.user = null
  await flushPromises()
  done({ ...view, version: 3, awards: [award] })
  await flushPromises()
  expect(w.text()).not.toContain(award.name)
  expect(w.text()).not.toContain('奖项修改已保存')
})
