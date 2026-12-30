import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { teamRegionApi as api } from './api'
const catalog = api
import { context, game } from './testFixtures'
import Page from './TeamRegionPage.vue'
vi.mock('./api', () => ({ teamRegionApi: { context: vi.fn(), save: vi.fn(), catalog: vi.fn() } }))
vi.mock('../../user/personal-game/api', () => ({
  gamePreferenceApi: { catalog: vi.fn(), readIntent: vi.fn(), saveIntent: vi.fn() },
}))
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(api.context).mockResolvedValue(structuredClone(context))
  vi.mocked(api.save).mockResolvedValue({ id: '11', version: 2, lifecycle: 'ACTIVE' })
  vi.mocked(catalog.catalog).mockResolvedValue({ items: [game], page: 1, size: 20, total: 1 })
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
      { path: '/test/:id', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>其他页</p>' } },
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
  await w.get('#team-region-mode').setValue('SELECTED')
  await w.get('#team-region-id').setValue('8')
  await w.get('#team-region-confirm').setValue(true)
}
async function submit(w: VueWrapper) {
  await w.get('form').trigger('submit')
  await flushPromises()
}
it('guest cannot read draft and does not access personal profiles', async () => {
  const { w } = await setup(true)
  expect(api.context).not.toHaveBeenCalled()
  expect(w.find('form').exists()).toBe(false)
})
it('explicit unknown and catalog selection need confirmation, no automatic save', async () => {
  const { w } = await setup()
  expect(w.get('#team-region-mode').element).toHaveProperty('value', 'UNKNOWN')
  await w.get('#team-region-mode').setValue('SELECTED')
  await w.get('#team-region-id').setValue('8')
  await submit(w)
  expect(api.save).not.toHaveBeenCalled()
  await w.get('#team-region-confirm').setValue(true)
  await submit(w)
  expect(api.save).toHaveBeenCalledWith(
    '11',
    { expectedVersion: 1, mode: 'SELECTED', regionId: '8' },
    expect.any(String),
  )
})
it('editing resets confirmation', async () => {
  const { w } = await setup()
  await choose(w)
  await w.get('#team-region-mode').setValue('UNKNOWN')
  expect(w.get('#team-region-confirm').element).toHaveProperty('checked', false)
  await submit(w)
  expect(api.save).not.toHaveBeenCalled()
})
it('disabled saved declaration can be read and explicitly cleared', async () => {
  vi.mocked(api.context).mockResolvedValue({
    ...structuredClone(context),
    draft: {
      ...context.draft,
      gameRegionRequirement: { mode: 'SELECTED', region: { ...game, enabled: false } },
    },
  })
  vi.mocked(catalog.catalog).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  const { w } = await setup()
  expect(w.text()).toContain('当前已停用')
  expect(button(w, '保存团队区服要求').attributes('disabled')).toBeDefined()
  await w.get('#team-region-mode').setValue('UNKNOWN')
  await w.get('#team-region-confirm').setValue(true)
  await submit(w)
  expect(api.save).toHaveBeenCalledWith(
    '11',
    { expectedVersion: 1, mode: 'UNKNOWN', regionId: null },
    expect.any(String),
  )
})
it.each(['PENDING', 'APPROVED'])('review status %s cannot edit', async (reviewStatus) => {
  const c = structuredClone(context)
  c.team.reviewStatus = c.draft.reviewStatus = reviewStatus
  vi.mocked(api.context).mockResolvedValue(c)
  const { w } = await setup()
  expect(w.get('fieldset').attributes('disabled')).toBeDefined()
  await submit(w)
  expect(api.save).not.toHaveBeenCalled()
})
it('version disagreement cannot write', async () => {
  const c = structuredClone(context)
  c.team.version = 2
  vi.mocked(api.context).mockResolvedValue(c)
  const { w } = await setup()
  expect(w.text()).toContain('两次读取')
  expect(button(w, '保存团队区服要求').attributes('disabled')).toBeDefined()
})
it('non game source cannot specify a project', async () => {
  const c = structuredClone(context)
  c.source!.content.categoryCode = 'TECHNOLOGY'
  vi.mocked(api.context).mockResolvedValue(c)
  const { w } = await setup()
  expect(w.get('option[value="SELECTED"]').attributes('disabled')).toBeDefined()
  expect(w.text()).toContain('仅电竞领域可指定区服')
})
it('unknown result recovers the identical body and key without automatic retry', async () => {
  vi.mocked(api.save).mockRejectedValueOnce(new Error('断网'))
  const { w } = await setup()
  await choose(w)
  await submit(w)
  expect(api.save).toHaveBeenCalledOnce()
  expect(w.text()).toContain('保存结果尚未确认')
  await button(w, '恢复原请求回执').trigger('click')
  await flushPromises()
  expect(api.save).toHaveBeenCalledTimes(2)
  expect(vi.mocked(api.save).mock.calls[1]).toEqual(vi.mocked(api.save).mock.calls[0])
})
it('realistic conflict retains the choice but requires explicit reread', async () => {
  vi.mocked(api.save).mockRejectedValueOnce(
    new ApiError(409, { code: 'CHANGED', message: '版本变化' }),
  )
  const { w } = await setup()
  await choose(w)
  await submit(w)
  expect(w.get('#team-region-id').element).toHaveProperty('value', '8')
  await submit(w)
  expect(api.save).toHaveBeenCalledOnce()
  await button(w, '重新读取团队区服要求').trigger('click')
  await button(w, '确认放弃并重新读取').trigger('click')
  await flushPromises()
  expect(w.get('#team-region-mode').element).toHaveProperty('value', 'UNKNOWN')
})
it.each([401, 403, 404])('private failure %s hides the editor', async (status) => {
  vi.mocked(api.context).mockRejectedValue(
    new ApiError(status, { code: 'DENIED', message: '无权读取' }),
  )
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(false)
})
it('late save after logout cannot restore team data', async () => {
  let resolve!: (v: { id: string; version: number; lifecycle: string }) => void
  vi.mocked(api.save).mockReturnValueOnce(
    new Promise((r) => {
      resolve = r
    }),
  )
  const { w, session } = await setup()
  await choose(w)
  await w.get('form').trigger('submit')
  session.user = null
  await flushPromises()
  resolve({ id: '11', version: 2, lifecycle: 'ACTIVE' })
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('团队区服要求已保存')
})

it('parent version disagreement prevents saving', async () => {
  const c = structuredClone(context)
  c.parent.teamVersion = 2
  vi.mocked(api.context).mockResolvedValue(c)
  const { w } = await setup()
  expect(button(w, '保存团队区服要求').attributes('disabled')).toBeDefined()
  await submit(w)
  expect(api.save).not.toHaveBeenCalled()
})
it('disabled parent blocks a new region choice', async () => {
  const c = structuredClone(context)
  c.parent.gamePlatformRequirement.platform!.enabled = false
  vi.mocked(api.context).mockResolvedValue(c)
  const { w } = await setup()
  await w.get('#team-region-mode').setValue('SELECTED')
  await w.get('#team-region-id').setValue('8')
  expect(button(w, '保存团队区服要求').attributes('disabled')).toBeDefined()
  await submit(w)
  expect(api.save).not.toHaveBeenCalled()
})
it('navigation can be cancelled without losing private choices', async () => {
  const ask = vi.spyOn(window, 'confirm').mockReturnValue(false)
  const { w, router } = await setup()
  await choose(w)
  await router.push('/elsewhere')
  expect(router.currentRoute.value.path).toBe('/test/11')
  expect(w.get('#team-region-id').element).toHaveProperty('value', '8')
  ask.mockReturnValue(true)
  await router.push('/elsewhere')
  expect(router.currentRoute.value.path).toBe('/elsewhere')
  ask.mockRestore()
})

it('game parent version disagreement prevents save and catalog reads', async () => {
  const c = structuredClone(context)
  c.gameParent.teamVersion = 2
  vi.mocked(api.context).mockResolvedValue(c)
  const { w } = await setup()
  expect(api.catalog).not.toHaveBeenCalled()
  expect(button(w, '保存团队区服要求').attributes('disabled')).toBeDefined()
})
it('disabled parent never requests a region catalog but allows clearing history', async () => {
  const c = structuredClone(context)
  c.parent.gamePlatformRequirement.platform!.enabled = false
  c.draft.gameRegionRequirement = { mode: 'SELECTED', region: { ...game, enabled: false } }
  vi.mocked(api.context).mockResolvedValue(c)
  const { w } = await setup()
  expect(api.catalog).not.toHaveBeenCalled()
  await w.get('#team-region-mode').setValue('UNKNOWN')
  await w.get('#team-region-confirm').setValue(true)
  await submit(w)
  expect(api.save).toHaveBeenCalledWith(
    '11',
    { expectedVersion: 1, mode: 'UNKNOWN', regionId: null },
    expect.any(String),
  )
})
it('catalog paging and searching do not lose the private selection', async () => {
  vi.mocked(api.catalog).mockResolvedValue({ items: [game], page: 1, size: 20, total: 21 })
  const { w } = await setup()
  await choose(w)
  await button(w, '下一页区服').trigger('click')
  await flushPromises()
  expect(api.catalog).toHaveBeenLastCalledWith(
    context.parent.gamePlatformRequirement.platform,
    2,
    '',
  )
  await w.get('#team-region-search').setValue('无结果')
  await button(w, '查找区服').trigger('click')
  await flushPromises()
  expect(api.catalog).toHaveBeenLastCalledWith(
    context.parent.gamePlatformRequirement.platform,
    1,
    '无结果',
  )
  expect(w.get('#team-region-id').element).toHaveProperty('value', '8')
  expect(api.save).not.toHaveBeenCalled()
})
it('late catalogs after logout cannot expose old choices', async () => {
  let resolve!: (v: { items: (typeof game)[]; page: number; size: number; total: number }) => void
  vi.mocked(api.catalog).mockReturnValueOnce(
    new Promise((r) => {
      resolve = r
    }),
  )
  const { w, session } = await setup()
  session.user = null
  await flushPromises()
  resolve({ items: [game], page: 1, size: 20, total: 1 })
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain(game.name)
})
