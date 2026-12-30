import { afterEach, beforeEach, it, expect, vi } from 'vitest'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { useSessionStore } from '../../stores/session'
import { ApiError } from '../../api/http'
import { teamLinkApi } from './team-link-api'
import { item } from './testFixtures'
import Page from './ExperienceTeamLinkPage.vue'
vi.mock('./team-link-api', () => ({ teamLinkApi: { context: vi.fn(), change: vi.fn() } }))
const candidate = {
    membershipId: '33',
    teamId: '11',
    scopeId: '22',
    competitionRevisionId: '44',
    competitionTitle: '合成来源（非真实）',
    categoryCode: 'TECHNOLOGY',
    joinedAt: '2026-01-01T00:00:00Z',
    leftAtSnapshot: null,
  },
  association = {
    ...candidate,
    linkedAt: '2026-02-01T00:00:00Z',
    sourceType: 'SITE_MEMBERSHIP' as const,
  }
const context = {
  view: { experienceId: item.id, version: 1, association: null },
  candidates: { items: [candidate], total: 1, page: 1, size: 20 },
  otherEvent: null,
}
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(teamLinkApi.context).mockResolvedValue(structuredClone(context))
  vi.mocked(teamLinkApi.change).mockResolvedValue({
    experienceId: item.id,
    version: 2,
    association,
  })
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
async function choose(w: VueWrapper) {
  await w.get('input[type=radio]').setValue()
  await w.get('input[type=checkbox]').setValue(true)
}
async function submit(w: VueWrapper) {
  await w.get('form').trigger('submit')
  await flushPromises()
}
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
it('guest never requests private association', async () => {
  const { w } = await setup(false)
  expect(w.text()).toContain('登录后继续')
  expect(teamLinkApi.context).not.toHaveBeenCalled()
})
it('requires explicit selection and confirmation with minimal command', async () => {
  const { w } = await setup()
  await submit(w)
  expect(teamLinkApi.change).not.toHaveBeenCalled()
  await choose(w)
  await submit(w)
  expect(teamLinkApi.change).toHaveBeenCalledWith(
    item.id,
    { expectedVersion: 1, action: 'LINK', membershipId: '33' },
    expect.any(String),
  )
  expect(w.text()).toContain('生成第 2 版')
})
it('explicit unlink sends null and preserves source distinction', async () => {
  vi.mocked(teamLinkApi.context).mockResolvedValue({
    view: { experienceId: item.id, version: 2, association },
    candidates: { items: [], total: 0, page: 1, size: 20 },
    otherEvent: null,
  })
  vi.mocked(teamLinkApi.change).mockResolvedValue({
    experienceId: item.id,
    version: 3,
    association: null,
  })
  const { w } = await setup()
  expect(w.text()).toContain('不表示现在仍在队')
  await choose(w)
  await submit(w)
  expect(teamLinkApi.change).toHaveBeenCalledWith(
    item.id,
    { expectedVersion: 2, action: 'UNLINK', membershipId: null },
    expect.any(String),
  )
  expect(w.text()).toContain('该版本未关联站内团队')
})
it.each([409, 429])('%s preserves and blocks choice until explicit reread', async (status) => {
  vi.mocked(teamLinkApi.change).mockRejectedValue(
    new ApiError(status, { code: 'CHANGED', message: '状态变化' }),
  )
  const { w } = await setup()
  await choose(w)
  await submit(w)
  expect(w.text()).toContain('当前选择已保留')
  await submit(w)
  expect(teamLinkApi.change).toHaveBeenCalledTimes(1)
  await button(w, '重新读取关联').trigger('click')
  expect(w.text()).toContain('重新读取会放弃')
  await button(w, '确认放弃并重新读取').trigger('click')
  await flushPromises()
  expect(w.get('input[type=radio]').element).toHaveProperty('checked', false)
})
it('unknown result retries identical command and key', async () => {
  vi.mocked(teamLinkApi.change).mockRejectedValueOnce(
    new ApiError(0, { code: 'NETWORK', message: '断网' }),
  )
  const { w } = await setup()
  await choose(w)
  await submit(w)
  const first = vi.mocked(teamLinkApi.change).mock.calls[0]
  expect(w.get('fieldset').attributes('disabled')).toBeDefined()
  await button(w, '重试原关联变更').trigger('click')
  await flushPromises()
  expect(vi.mocked(teamLinkApi.change).mock.calls[1]).toEqual(first)
})
it('historical view is read only and shows escaped source text', async () => {
  vi.mocked(teamLinkApi.context).mockResolvedValue({
    view: {
      experienceId: item.id,
      version: 1,
      association: { ...association, competitionTitle: '<img src=x>' },
    },
    candidates: null,
    otherEvent: null,
  })
  const { w } = await setup(true, true)
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).toContain('<img src=x>')
  expect(w.find('img').exists()).toBe(false)
  expect(teamLinkApi.context).toHaveBeenCalledWith(item.id, 1, 1)
})
it('empty candidates explain absence without asserting no experience', async () => {
  vi.mocked(teamLinkApi.context).mockResolvedValue({
    ...context,
    candidates: { items: [], total: 0, page: 1, size: 20 },
  })
  const { w } = await setup()
  expect(w.text()).toContain('未列出不代表没有参赛经历')
})
it('late command cannot expose prior account response', async () => {
  let done!: (v: Awaited<ReturnType<typeof teamLinkApi.change>>) => void
  vi.mocked(teamLinkApi.change).mockReturnValue(new Promise((r) => (done = r)))
  const { w, session } = await setup()
  await choose(w)
  await w.get('form').trigger('submit')
  session.user = null
  await flushPromises()
  done({ experienceId: item.id, version: 2, association })
  await flushPromises()
  expect(w.text()).not.toContain('团队关联已保存')
  expect(w.text()).not.toContain(candidate.competitionTitle)
})
it.each([401, 403, 404])('command %s clears private candidate and input', async (status) => {
  vi.mocked(teamLinkApi.change).mockRejectedValue(
    new ApiError(status, { code: 'DENIED', message: '拒绝' }),
  )
  const { w } = await setup()
  await choose(w)
  await submit(w)
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain(candidate.competitionTitle)
})
it('independent event reference requires explicit unlink before team linking', async () => {
  vi.mocked(teamLinkApi.context).mockResolvedValue({
    ...context,
    candidates: null,
    otherEvent: {
      experienceId: item.id,
      version: 1,
      association: {
        scopeId: '22',
        competitionRevisionId: '44',
        competitionTitle: '合成赛事',
        categoryCode: 'TECHNOLOGY',
        editionName: '合成届次',
        scopeName: null,
        linkedAt: '2026-02-01T00:00:00Z',
        referenceType: 'USER_EVENT_REFERENCE',
      },
    },
  })
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).toContain('切换前请先明确解除')
  const link = w.findAll('a').find((a) => a.text() === '查看并解除独立赛事引用')!
  expect(link.attributes('href')).toBe(`/account/experiences/${item.id}/event-link`)
  expect(teamLinkApi.change).not.toHaveBeenCalled()
})
