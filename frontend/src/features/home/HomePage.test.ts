import { expect, it, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { createPinia } from 'pinia'
import { useSessionStore } from '../../stores/session'
import type { UserProfile } from '../auth/types'
import { http } from '../../api/http'
import { readRecommendations } from '../matching/recommendations/api'
import { esportsEnabled } from '../release/features'
import { discoveryApi } from '../competition/discovery/api'
import { moderationApi } from '../competition/moderation/api'
import type { PublicItem } from '../competition/discovery/types'
import { source } from '../team/recruitment/testFixtures'
import Home from './HomePage.vue'
import Picker from '../matching/recommendations/CompetitionPicker.vue'

vi.mock('../../api/http', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../api/http')>()),
  http: { get: vi.fn() },
}))
vi.mock('../matching/recommendations/api', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../matching/recommendations/api')>()),
  readRecommendations: vi.fn(),
}))
vi.mock('../competition/discovery/api', () => ({ discoveryApi: { list: vi.fn() } }))
vi.mock('../competition/moderation/api', () => ({ moderationApi: { publicDetail: vi.fn() } }))
const event = {
  id: '21',
  title: '合成体育赛事',
  categoryCode: 'SPORTS',
  editionName: '合成届次',
  entryMode: 'TEAM',
  registrationStatus: 'CLOSED',
  sourceVerifiedAt: '2026-12-24T00:00:00Z',
} as PublicItem
const list = (items: PublicItem[]) => ({
  page: 1,
  size: 10,
  items,
  total: items.length,
  evaluatedAt: '2026-12-25T12:00:00Z',
})

beforeEach(() => {
  vi.resetAllMocks()
  esportsEnabled.value = false
  vi.mocked(http.get).mockImplementation(
    async (path) =>
      ({
        data: {
          data:
            path === '/me/team-summary'
              ? { managedTeams: 3, pendingApplications: 2, receivedPendingInvitations: 1 }
              : [],
        },
      }) as Awaited<ReturnType<typeof http.get>>,
  )
})
async function openHome(signedIn = false) {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/:pathMatch(.*)*', component: Home }],
  })
  await router.push('/')
  const pinia = createPinia()
  const session = useSessionStore(pinia)
  if (signedIn) session.user = { id: '71', nickname: '合成用户', roles: ['USER'] } as UserProfile
  const w = mount(Home, { global: { plugins: [router, pinia] } })
  await flushPromises()
  return { w, router, session }
}
it('shows a real item without converting a closed registration into an invitation to register', async () => {
  vi.mocked(discoveryApi.list).mockResolvedValue(list([event]))
  const { w, router } = await openHome()
  expect(discoveryApi.list).toHaveBeenCalledWith(
    expect.objectContaining({ sort: 'VERIFIED_DESC' }),
    1,
  )
  expect(w.text()).toContain('报名时间已截止')
  expect(w.get('.home-feature-link').attributes('href')).toBe('/competitions/21')
  expect(w.get('.home-domains a:last-child').attributes('href')).toBe(
    '/competitions?categoryCode=SPORTS',
  )
  await w.get('input').setValue('  测试 + 科技  ')
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({ q: '测试 + 科技' })
  w.unmount()
})
it.each([
  ['ENDED', 'UNKNOWN', '赛事已结束'],
  ['CANCELLED', 'OPEN', '赛事已取消'],
  ['ONGOING', 'UNKNOWN', '报名时间待核实'],
])('keeps %s distinct from registration %s', async (eventProgress, registrationStatus, label) => {
  vi.mocked(discoveryApi.list).mockResolvedValue(
    list([{ ...event, eventProgress, registrationStatus }]),
  )
  const { w } = await openHome()
  expect(w.get('.home-feature-info span').text()).toBe(label)
  w.unmount()
})
it('keeps the search usable with unavailable data and no promoted esports record', async () => {
  vi.mocked(discoveryApi.list)
    .mockRejectedValueOnce(new Error())
    .mockResolvedValue(list([{ ...event, title: '不可显示', categoryCode: 'ESPORTS' }]))
  const { w } = await openHome()
  expect(w.text()).toContain('暂时无法读取赛事')
  expect(w.find('form').exists()).toBe(true)
  await w.get('.home-feature button').trigger('click')
  await flushPromises()
  expect(w.text()).toContain('暂时没有已公开的赛事')
  expect(w.text()).not.toContain('不可显示')
  expect(w.text()).not.toContain('电竞')
  w.unmount()
})
it('lets the user select an approved team competition by name, preserving its real category and id', async () => {
  vi.mocked(discoveryApi.list).mockResolvedValue(
    list([
      event,
      { ...event, id: '3', categoryCode: 'ESPORTS' },
      { ...event, id: '4', entryMode: 'INDIVIDUAL' },
    ]),
  )
  const w = mount(Picker, { props: { selected: '', disabled: false } })
  await w.get('button').trigger('click')
  await flushPromises()
  expect(discoveryApi.list).toHaveBeenCalledWith(expect.objectContaining({ entryMode: 'TEAM' }), 10)
  expect(w.findAll('li')).toHaveLength(1)
  await w.get('li button').trigger('click')
  expect(w.emitted('choose')).toEqual([['21', 'SPORTS']])
  vi.mocked(moderationApi.publicDetail).mockResolvedValue(source)
  await w.setProps({ selected: '21' })
  await flushPromises()
  expect(w.get('button').text()).toContain(source.content.title)
  await w.get('.picker-actions button:last-child').trigger('click')
  expect(w.emitted('choose')?.[1]).toEqual(['', ''])
  w.unmount()
})

it('prioritizes real future deadlines, skipping past, suspended, ended, disabled and cancelled events', async () => {
  const future = {
    ...event,
    id: '88',
    title: '即将截止',
    registrationStatus: 'UNKNOWN',
    registrationOpensAt: null,
    registrationClosesAt: '2026-12-26T09:00:00Z',
  }
  vi.mocked(discoveryApi.list)
    .mockResolvedValueOnce(list([event]))
    .mockResolvedValueOnce(
      list([
        { ...future, id: '80', registrationClosesAt: '2026-12-25T12:00:00Z' },
        { ...future, id: '81', eventProgress: 'ENDED' },
        { ...future, id: '82', eventProgress: 'CANCELLED' },
        { ...future, id: '83', registrationStatus: 'SUSPENDED' },
        { ...future, id: '84', categoryCode: 'ESPORTS' },
        future,
      ]),
    )
  const { w } = await openHome()
  expect(discoveryApi.list).toHaveBeenNthCalledWith(
    2,
    expect.objectContaining({ sort: 'DEADLINE_ASC', closesFrom: '2026-12-25T12:00:00Z' }),
    20,
  )
  expect(w.get('.home-feature-link').attributes('href')).toBe('/competitions/88')
  expect(w.get('.home-feature-info').text()).toContain('报名开始时间待核实')
  expect(w.get('.home-feature-info time').text()).toContain('17:00')
  expect(w.findAll('.board-rows li')).toHaveLength(1)
  expect(http.get).toHaveBeenCalledTimes(1)
  expect(http.get).toHaveBeenCalledWith('/teams/active-competitions')
  expect(readRecommendations).not.toHaveBeenCalled()
  w.unmount()
})
it('retains a verified event when the calendar fails and shows only real activity', async () => {
  vi.mocked(discoveryApi.list)
    .mockResolvedValueOnce(list([event]))
    .mockRejectedValueOnce(new Error('calendar down'))
  vi.mocked(http.get).mockResolvedValueOnce({
    data: {
      data: [
        { scopeId: '27', title: '招募中的赛事', teamCount: 2, categoryCode: 'SPORTS' },
        { scopeId: '28', title: '已关闭的项目', teamCount: 9, categoryCode: 'ESPORTS' },
      ],
    },
  })
  const { w } = await openHome()
  expect(w.text()).toContain('暂时无法核对截止时间')
  expect(w.get('.home-feature-link').attributes('href')).toBe('/competitions/21')
  expect(w.get('.board-rows a').attributes('href')).toBe('/competitions/27/teams?vacancyOnly=true')
  expect(w.text()).toContain('2 支队伍')
  expect(w.text()).not.toContain('已关闭的项目')
  w.unmount()
})
it('requests only counts on login and fetches recommendations only on demand, clearing them on change', async () => {
  vi.mocked(discoveryApi.list).mockResolvedValue(list([]))
  vi.mocked(readRecommendations).mockResolvedValue({
    items: [],
    hasMore: false,
    nextCursor: null,
    evaluatedAt: '2026-12-25T10:00:00Z',
    emptyReason: 'NO_PUBLIC_POSITIONS',
    policyVersion: 'local',
    notice: '',
  })
  const { w, session } = await openHome(true)
  const bar = w.get('.workspace-strip')
  expect(bar.text()).toContain('待处理邀请 1')
  expect(http.get).toHaveBeenCalledTimes(2)
  expect(http.get).toHaveBeenCalledWith('/me/team-summary')
  await bar.get('select').setValue('SPORTS')
  expect(readRecommendations).not.toHaveBeenCalled()
  await bar.get('.peek-controls button').trigger('click')
  await flushPromises()
  expect(readRecommendations).toHaveBeenCalledWith(undefined, undefined, { categoryCode: 'SPORTS' })
  expect(bar.text()).toContain('暂时没有公开岗位')
  await bar.get('select').setValue('')
  await flushPromises()
  expect(bar.text()).not.toContain('暂时没有公开岗位')
  expect(readRecommendations).toHaveBeenCalledTimes(1)
  session.user = null
  await flushPromises()
  expect(w.find('.workspace-strip').exists()).toBe(false)
  w.unmount()
})
