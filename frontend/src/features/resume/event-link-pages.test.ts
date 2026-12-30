import { afterEach, beforeEach, it, expect, vi } from 'vitest'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { useSessionStore } from '../../stores/session'
import { ApiError } from '../../api/http'
import { eventLinkApi } from './event-link-api'
import { item } from './testFixtures'
import Page from './ExperienceEventLinkPage.vue'
vi.mock('./event-link-api', () => ({ eventLinkApi: { context: vi.fn(), change: vi.fn() } }))
const candidate = {
    scopeId: '22',
    competitionRevisionId: '44',
    competitionTitle: '合成来源（非真实）',
    categoryCode: 'TECHNOLOGY',
    editionName: '合成届次',
    scopeName: null,
  },
  association = {
    ...candidate,
    linkedAt: '2026-02-01T00:00:00Z',
    referenceType: 'USER_EVENT_REFERENCE' as const,
  }
const context = {
  view: { experienceId: item.id, version: 1, association: null },
  candidates: { items: [candidate], total: 1, page: 1, size: 20 },
  otherTeam: { experienceId: item.id, version: 1, association: null },
}
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(eventLinkApi.context).mockResolvedValue(structuredClone(context))
  vi.mocked(eventLinkApi.change).mockResolvedValue({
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
  await w.findAll('form').at(-1)!.trigger('submit')
  await flushPromises()
}
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
it('guest never requests private association', async () => {
  const { w } = await setup(false)
  expect(w.text()).toContain('登录后继续')
  expect(eventLinkApi.context).not.toHaveBeenCalled()
})
it('requires explicit selection and confirmation with minimal command', async () => {
  const { w } = await setup()
  await submit(w)
  expect(eventLinkApi.change).not.toHaveBeenCalled()
  await choose(w)
  await submit(w)
  expect(eventLinkApi.change).toHaveBeenCalledWith(
    item.id,
    { expectedVersion: 1, action: 'LINK', scopeId: '22', expectedCompetitionRevisionId: '44' },
    expect.any(String),
  )
  expect(w.text()).toContain('生成第 2 版')
})
it('explicit unlink sends null and preserves source distinction', async () => {
  vi.mocked(eventLinkApi.context).mockResolvedValue({
    view: { experienceId: item.id, version: 2, association },
    candidates: { items: [], total: 0, page: 1, size: 20 },
    otherTeam: { experienceId: item.id, version: 1, association: null },
  })
  vi.mocked(eventLinkApi.change).mockResolvedValue({
    experienceId: item.id,
    version: 3,
    association: null,
  })
  const { w } = await setup()
  expect(w.text()).toContain('不证明官方报名或参赛')
  await choose(w)
  await submit(w)
  expect(eventLinkApi.change).toHaveBeenCalledWith(
    item.id,
    { expectedVersion: 2, action: 'UNLINK', scopeId: null, expectedCompetitionRevisionId: null },
    expect.any(String),
  )
  expect(w.text()).toContain('该版本未独立引用站内赛事')
})
it.each([409, 429])('%s preserves and blocks choice until explicit reread', async (status) => {
  vi.mocked(eventLinkApi.change).mockRejectedValue(
    new ApiError(status, { code: 'CHANGED', message: '状态变化' }),
  )
  const { w } = await setup()
  await choose(w)
  await submit(w)
  expect(w.text()).toContain('当前选择已保留')
  await submit(w)
  expect(eventLinkApi.change).toHaveBeenCalledTimes(1)
  await button(w, '重新读取赛事引用').trigger('click')
  expect(w.text()).toContain('重新读取会放弃')
  await button(w, '确认放弃并重新读取').trigger('click')
  await flushPromises()
  expect(w.get('input[type=radio]').element).toHaveProperty('checked', false)
})
it('unknown result retries identical command and key', async () => {
  vi.mocked(eventLinkApi.change).mockRejectedValueOnce(
    new ApiError(0, { code: 'NETWORK', message: '断网' }),
  )
  const { w } = await setup()
  await choose(w)
  await submit(w)
  const first = vi.mocked(eventLinkApi.change).mock.calls[0]
  expect(w.get('fieldset').attributes('disabled')).toBeDefined()
  await button(w, '重试原赛事引用变更').trigger('click')
  await flushPromises()
  expect(vi.mocked(eventLinkApi.change).mock.calls[1]).toEqual(first)
})
it('historical view is read only and shows escaped source text', async () => {
  vi.mocked(eventLinkApi.context).mockResolvedValue({
    view: {
      experienceId: item.id,
      version: 1,
      association: { ...association, competitionTitle: '<img src=x>' },
    },
    candidates: null,
    otherTeam: { experienceId: item.id, version: 1, association: null },
  })
  const { w } = await setup(true, true)
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).toContain('<img src=x>')
  expect(w.find('img').exists()).toBe(false)
  expect(eventLinkApi.context).toHaveBeenCalledWith(item.id, 1, '', 1)
})
it('empty candidates explain absence without asserting no experience', async () => {
  vi.mocked(eventLinkApi.context).mockResolvedValue({
    ...context,
    candidates: { items: [], total: 0, page: 1, size: 20 },
    otherTeam: { experienceId: item.id, version: 1, association: null },
  })
  const { w } = await setup()
  expect(w.text()).toContain('未列出不代表没有参赛经历')
})
it('late command cannot expose prior account response', async () => {
  let done!: (v: Awaited<ReturnType<typeof eventLinkApi.change>>) => void
  vi.mocked(eventLinkApi.change).mockReturnValue(new Promise((r) => (done = r)))
  const { w, session } = await setup()
  await choose(w)
  await w.findAll('form').at(-1)!.trigger('submit')
  session.user = null
  await flushPromises()
  done({ experienceId: item.id, version: 2, association })
  await flushPromises()
  expect(w.text()).not.toContain('赛事引用已保存')
  expect(w.text()).not.toContain(candidate.competitionTitle)
})
it.each([401, 403, 404])('command %s clears private candidate and input', async (status) => {
  vi.mocked(eventLinkApi.change).mockRejectedValue(
    new ApiError(status, { code: 'DENIED', message: '拒绝' }),
  )
  const { w } = await setup()
  await choose(w)
  await submit(w)
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain(candidate.competitionTitle)
})

it('search clears old choice and sends only applied keyword', async () => {
  const { w } = await setup()
  await choose(w)
  await w.get('#event-reference-query').setValue('  合成  ')
  await w.findAll('form')[0]!.trigger('submit')
  await flushPromises()
  expect(eventLinkApi.context).toHaveBeenLastCalledWith(item.id, 1, '合成', undefined)
  expect(w.get('input[type=radio]').element).toHaveProperty('checked', false)
  expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', false)
})
it('invalid search never fetches a new page', async () => {
  const { w } = await setup()
  await w.get('#event-reference-query').setValue('x'.repeat(101))
  await w.findAll('form')[0]!.trigger('submit')
  expect(w.text()).toContain('关键词最多100字')
  expect(eventLinkApi.context).toHaveBeenCalledTimes(1)
})
it('team association requires explicit unlink on its own page', async () => {
  vi.mocked(eventLinkApi.context).mockResolvedValue({
    ...context,
    candidates: null,
    otherTeam: {
      experienceId: item.id,
      version: 1,
      association: {
        membershipId: '33',
        teamId: '11',
        scopeId: '22',
        competitionRevisionId: '44',
        competitionTitle: '合成',
        categoryCode: 'TECHNOLOGY',
        joinedAt: '2026-01-01T00:00:00Z',
        leftAtSnapshot: null,
        linkedAt: '2026-02-01T00:00:00Z',
        sourceType: 'SITE_MEMBERSHIP',
      },
    },
  })
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(false)
  const link = w.findAll('a').find((a) => a.text() === '查看并解除团队关联')!
  expect(link.attributes('href')).toBe('/account/experiences/' + item.id + '/team-link')
  expect(eventLinkApi.change).not.toHaveBeenCalled()
})
