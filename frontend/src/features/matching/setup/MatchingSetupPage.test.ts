import { beforeEach, afterEach, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { useSessionStore } from '../../../stores/session'
import type { UserProfile } from '../../auth/types'
import { loginQuery } from '../../auth/login-return'
import { http } from '../../../api/http'
import { esportsEnabled } from '../../release/features'
import { matchingProfileApi } from '../../user/matching-profile/api'
import { matchingConsentApi } from '../../user/matching-consent/api'
import { readChecks } from './readiness'
import Page from './MatchingSetupPage.vue'

const person = { id: '1', nickname: '测试本人', roles: ['USER'] } as UserProfile
const entry = (
  field: string,
  state: string,
  useForMatching = false,
  requiresBaseConsent = false,
) => ({
  field,
  state,
  useForMatching,
  requiresBaseConsent,
})
const wire = (area: string, checks: (ReturnType<typeof entry> & Record<string, unknown>)[]) =>
  ({ data: { data: { area, checks } } }) as Awaited<ReturnType<typeof http.get>>
const general = () =>
  wire('general', [
    entry('GOALS', 'FILLED'),
    entry('SKILLS', 'EMPTY', true),
    entry('COMMON_TIME', 'EMPTY'),
    entry('PREFERENCES', 'EMPTY'),
    entry('MODE', 'EMPTY'),
    entry('EXPERIENCE', 'UNDECLARED'),
    { ...entry('CITY', 'unknown_PRIVATE_GOAL'), raw: '不回显的项目', edit: 'https://example.org' },
  ])
beforeEach(() => {
  vi.spyOn(http, 'get').mockResolvedValue(general())
  vi.spyOn(matchingProfileApi, 'read')
  vi.spyOn(matchingConsentApi, 'read')
  esportsEnabled.value = false
})
afterEach(() => {
  vi.restoreAllMocks()
  esportsEnabled.value = false
})

async function open(path: string, signedIn = true) {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/:pathMatch(.*)*', component: Page }],
  })
  await router.push(path)
  const pinia = createPinia()
  const session = useSessionStore(pinia)
  session.user = signedIn ? person : null
  const w = mount(Page, { global: { plugins: [pinia, router], stubs: { ElSkeleton: true } } })
  await flushPromises()
  return { w, session, router }
}
it('never reads guest data, returns only an allowlisted area after login and guards esports', async () => {
  const path = '/account/matching-setup'
  const { w } = await open(path + '?area=esports', false)
  expect(w.text()).not.toContain('电竞')
  expect(w.text()).toContain('登录后继续')
  expect(matchingProfileApi.read).not.toHaveBeenCalled()
  expect(http.get).not.toHaveBeenCalled()
  expect(loginQuery(path, { area: 'sports', secret: 'private' })).toEqual({
    next: path,
    area: 'sports',
  })
  expect(loginQuery(path, { area: 'https://example.test' })).toEqual({
    next: path,
    area: 'general',
  })
  await expect(readChecks('esports')).rejects.toThrow()
  w.unmount()
})
it('distinguishes filling from consent, reports partial failure and does not expose actual values', async () => {
  const { w } = await open('/account/matching-setup')
  const row = (title: string) => w.findAll('tbody tr').find((r) => r.text().includes(title))!
  expect(http.get).toHaveBeenCalledTimes(1)
  expect(http.get).toHaveBeenCalledWith('/me/matching-setup', { params: { area: 'general' } })
  expect(matchingProfileApi.read).not.toHaveBeenCalled()
  expect(row('合作目标').text()).toMatch(/已填写.*未授权/)
  expect(row('技能标签').text()).toMatch(/未填写.*已允许/)
  expect(row('合作城市').text()).toContain('读取失败')
  expect(w.text()).not.toContain('PRIVATE_GOAL')
  expect(w.get('[aria-label="管理技能标签授权"]').attributes('href')).toBe(
    '/account/matching-consent',
  )
  expect(
    vi
      .mocked(http.get)
      .mock.calls.every(([url]) => !url.includes('sport') && !url.includes('game')),
  ).toBe(true)
  w.unmount()
})
it('keeps explicit no-venue, disabled options, and permission states separate', async () => {
  vi.mocked(http.get).mockResolvedValueOnce(
    wire('sports', [
      entry('SPORT', 'NONE', true),
      { ...entry('POSITION', 'CHECK'), name: '不回显的项目' },
      { ...entry('VENUE', 'NO_VENUE'), city: '不回显城市' },
    ]),
  )
  const rows = await readChecks('sports')
  expect(rows[0]).toMatchObject({ state: '暂无意愿', use: true })
  expect(rows[1]?.state).toBe('需核对')
  expect(rows[3]?.state).toBe('暂无可达场地')
  expect(JSON.stringify(rows)).not.toMatch(/不回显|PRIVATE_GOAL/)
})
it('does not read other pages as if complete; redirects missing base consent to its own editor', async () => {
  esportsEnabled.value = true
  vi.mocked(http.get).mockResolvedValueOnce(
    wire('esports', [entry('GAME', 'EMPTY', false, true), entry('PLATFORM', 'SEE_SAVED')]),
  )
  const rows = await readChecks('esports')
  expect(rows[0]).toMatchObject({ use: false, prerequisite: '/account/game-matching' })
  expect(rows[1]?.state).toBe('查看已保存项')
  expect(rows[5]?.use).toBeNull()
  expect(matchingConsentApi.read).not.toHaveBeenCalled()
})
it('discards stale results when the area or login changes', async () => {
  let complete!: (v: ReturnType<typeof general>) => void
  vi.mocked(http.get)
    .mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          complete = resolve
        }),
    )
    .mockResolvedValueOnce(wire('sports', [entry('LEVEL', 'FILLED')]))
  const { w, router, session } = await open('/account/matching-setup?area=general')
  await router.push('/account/matching-setup?area=sports')
  await flushPromises()
  complete(general())
  await flushPromises()
  expect(w.text()).toContain('自评水平')
  expect(w.text()).not.toContain('技能标签')
  session.user = null
  await flushPromises()
  expect(w.find('table').exists()).toBe(false)
  w.unmount()
})

it('fails closed on a wrong area, duplicates, contradictory permission or an unavailable endpoint', async () => {
  vi.mocked(http.get).mockResolvedValueOnce(wire('sports', []))
  await expect(readChecks('general')).rejects.toThrow('匹配状态')
  vi.mocked(http.get).mockResolvedValueOnce(
    wire('general', [
      entry('SKILLS', 'FILLED', true),
      entry('SKILLS', 'EMPTY'),
      entry('COMMON_TIME', 'FILLED', true, true),
      entry('GOALS', '__proto__'),
    ]),
  )
  expect(
    (await readChecks('general')).every((row) => row.use === null && row.state === '读取失败'),
  ).toBe(true)
  vi.mocked(http.get).mockRejectedValueOnce(new Error('单次服务异常'))
  await expect(readChecks('sports')).rejects.toThrow('单次服务异常')
  expect(http.get).toHaveBeenCalledTimes(3)
  expect(matchingProfileApi.read).not.toHaveBeenCalled()
})
it.each(['general', 'sports', 'esports'] as const)(
  '领域 %s 的授权和填写入口各有一处，状态逐项保留',
  async (area) => {
    esportsEnabled.value = true
    const names = {
      general: ['SKILLS', 'COMMON_TIME', 'GOALS', 'PREFERENCES', 'MODE', 'CITY', 'EXPERIENCE'],
      sports: ['SPORT', 'POSITION', 'LEVEL', 'VENUE', 'TIME', 'GOALS'],
      esports: ['GAME', 'PLATFORM', 'REGION', 'ROLE', 'RANK', 'TIME', 'GOAL', 'COMMUNICATION'],
    }[area]
    vi.mocked(http.get).mockResolvedValueOnce(
      wire(
        area,
        names.map((key) =>
          entry(key, 'EMPTY', false, area === 'esports' && !['ROLE', 'RANK'].includes(key)),
        ),
      ),
    )
    const { w } = await open('/account/matching-setup?area=' + area)
    const urls = w.findAll('a').map((a) => a.attributes('href'))
    expect(new Set(urls).size).toBe(urls.length)
    expect(w.findAll('tbody tr')).toHaveLength(names.length)
    expect(
      w.findAll('tbody tr td:nth-of-type(2)').every((cell) => cell.text().includes('未授权')),
    ).toBe(true)
    if (area === 'sports') {
      for (const target of [
        'personal-sport',
        'sport-positions',
        'sport-position-matching',
        'sport-levels',
        'sport-level-matching',
        'sport-venues',
        'sport-venue-matching',
        'sport-time-matching',
        'recommendation-sharing',
        'matching-profile',
        'matching-consent',
      ])
        expect(urls).toContain('/account/' + target)
      expect(
        w.get('[href="/account/matching-profile"]').element.parentElement?.getAttribute('rowspan'),
      ).toBe('2')
    }
    if (area === 'general')
      expect(
        w.get('[href="/account/matching-consent"]').element.parentElement?.getAttribute('rowspan'),
      ).toBe('4')
    if (area === 'esports')
      for (const target of [
        'game-profile?tab=access',
        'game-matching',
        'game-region-matching',
        'game-platform-matching',
        'matching-consent',
      ])
        expect(urls).toContain('/account/' + target)
    w.unmount()
  },
)
