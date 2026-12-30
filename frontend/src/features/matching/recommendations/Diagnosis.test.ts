import { afterEach, beforeEach, it, expect, vi } from 'vitest'
import { createPinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { mount, flushPromises } from '@vue/test-utils'
import { http } from '../../../api/http'
import { useSessionStore } from '../../../stores/session'
import type { UserProfile } from '../../auth/types'
import { esportsEnabled } from '../../release/features'
import { readRecommendations, type Page as Results } from './api'
import Page from './RecommendationsPage.vue'

vi.mock('./api', async (original) => ({
  ...(await original<typeof import('./api')>()),
  readRecommendations: vi.fn(),
}))
const blank: Results = {
  emptyReason: 'NO_AVAILABLE_MATCH',
  items: [],
  hasMore: false,
  nextCursor: null,
  evaluatedAt: '2026-12-27T01:00:00Z',
  policyVersion: 'test',
  notice: '测试',
}
function response(area = 'sports') {
  const checks = ['SPORT', 'POSITION', 'LEVEL', 'VENUE', 'TIME', 'GOALS'].map((field, index) => ({
    field,
    state: ['NONE', 'FILLED', 'EMPTY', 'NO_VENUE', 'CHECK', 'FILLED'][index],
    useForMatching: index === 5,
    requiresBaseConsent: false,
    privateAnswer: '故意附带的私人资料',
  }))
  return { data: { data: { area, checks } } } as Awaited<ReturnType<typeof http.get>>
}
beforeEach(() => {
  vi.mocked(readRecommendations).mockResolvedValue(blank)
  vi.spyOn(http, 'get').mockResolvedValue(response())
  esportsEnabled.value = true
})
afterEach(() => {
  vi.restoreAllMocks()
  esportsEnabled.value = false
})
async function open(path = '/account/recommendations?categoryCode=SPORTS') {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/account/teams/:id/recommendations/:code', component: Page },
      { path: '/:pathMatch(.*)*', component: Page },
    ],
  })
  await router.push(path)
  const pinia = createPinia()
  const session = useSessionStore(pinia)
  session.user = { id: '1', roles: ['USER'] } as UserProfile
  const w = mount(Page, {
    global: { plugins: [pinia, router], stubs: { CompetitionPicker: true, ElSkeleton: true } },
  })
  await flushPromises()
  return { w, router, session }
}
it('fetches just the selected status on request, never asks for extra grants for explicit NONE, and clears on filter change', async () => {
  const { w, router } = await open()
  expect(http.get).not.toHaveBeenCalled()
  expect(w.findAll('.diagnosis-controls button')).toHaveLength(1)
  await w.get('.diagnosis-controls button').trigger('click')
  await flushPromises()
  expect(http.get).toHaveBeenCalledTimes(1)
  expect(http.get).toHaveBeenCalledWith('/me/matching-setup', { params: { area: 'sports' } })
  const panel = w.get('.profile-diagnosis')
  expect(panel.text()).toContain('暂无可达场地')
  expect(panel.text()).not.toContain('故意附带的私人资料')
  expect(panel.find('a[href="/account/sport-venue-matching"]').exists()).toBe(false)
  expect(panel.get('[aria-label="自评水平 · 按需填写"]').attributes('href')).toBe(
    '/account/sport-levels',
  )
  expect(panel.get('[aria-label="运动位置 · 查看使用授权"]').attributes('href')).toBe(
    '/account/sport-position-matching',
  )
  await router.push('/account/recommendations')
  await flushPromises()
  expect(w.find('.profile-diagnosis').exists()).toBe(false)
  expect(w.get('.diagnosis-controls').text()).toContain('知识与创作')
  expect(w.get('.diagnosis-controls').text()).not.toContain('电竞')
  w.unmount()
})
it('no inventory and captain searches never open a personal diagnosis panel', async () => {
  vi.mocked(readRecommendations).mockResolvedValueOnce({
    ...blank,
    emptyReason: 'NO_PUBLIC_POSITIONS',
  })
  const { w, router } = await open()
  expect(w.text()).toContain('无需为此更改资料授权')
  expect(w.find('a[href*="teamCreatable=true"]').exists()).toBe(true)
  expect(w.find('.diagnosis-controls').exists()).toBe(false)
  await router.push('/account/teams/25/recommendations/DEV')
  await flushPromises()
  expect(w.text()).toContain('为岗位寻找合作对象')
  expect(w.find('.diagnosis-controls').exists()).toBe(false)
  expect(http.get).not.toHaveBeenCalled()
  w.unmount()
})
it('shows incomplete checks for actual pending results and forgets delayed private replies on logout', async () => {
  vi.mocked(readRecommendations).mockResolvedValueOnce({
    ...blank,
    emptyReason: null,
    items: [
      {
        teamId: '1',
        userId: null,
        positionCode: 'DEV',
        categoryCode: 'SPORTS',
        recruitmentVersion: 1,
        teamName: '测试',
        positionTitle: '岗位',
        status: 'NEEDS_CONFIRMATION',
        score: null,
        coverage: null,
        parts: [],
        reasons: [],
        missing: [],
        confirmation: '需本人核对',
        officialEligibility: '待确认',
        ruleVersion: '1',
        policyVersion: '1',
        evaluatedAt: blank.evaluatedAt,
      },
    ],
  })
  let finish!: (v: ReturnType<typeof response>) => void
  vi.mocked(http.get).mockImplementationOnce(
    () =>
      new Promise((resolve) => {
        finish = resolve
      }),
  )
  const { w, session } = await open()
  await w.get('.diagnosis-controls button').trigger('click')
  await flushPromises()
  session.user = null
  await flushPromises()
  finish(response())
  await flushPromises()
  expect(w.find('.profile-diagnosis').exists()).toBe(false)
  expect(w.text()).not.toContain('暂无可达场地')
  w.unmount()
})
