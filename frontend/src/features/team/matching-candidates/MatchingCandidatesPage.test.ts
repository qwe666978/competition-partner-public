import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { readCandidates, type CandidatePage } from './api'
import Page from './MatchingCandidatesPage.vue'
vi.mock('./api', async (original) => ({
  ...(await original<typeof import('./api')>()),
  readCandidates: vi.fn(),
}))
const batch = (): CandidatePage => ({
  items: [
    {
      teamName: '合成团队',
      positionTitle: '合成岗位',
      preview: {
        teamId: '11',
        recruitmentVersion: 3,
        positionCode: 'DEV',
        evaluatedAt: '2026-12-03T00:00:00Z',
        ruleVersion: 'rule-v1',
        status: 'NEEDS_CONFIRMATION',
        message: '部分条件待确认',
      },
    },
  ],
  hasMore: false,
  nextCursor: null,
  notice: '仍需本人及官方确认',
})
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(readCandidates).mockResolvedValue(batch())
})
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))
async function setup(signed = true, path = '/account/matching-candidates') {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (signed)
    session.user = {
      id: '1',
      email: 'fixture@example.test',
      nickname: '合成用户',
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
      { path: '/account/matching-candidates', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>测试页</p>' } },
    ],
  })
  await router.push(path)
  const w = mount(Page, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session, router }
}
it('guest does not request data', async () => {
  const { w } = await setup(false)
  expect(readCandidates).not.toHaveBeenCalled()
  expect(w.text()).toContain('登录后继续')
})
it('shows only pending copy and versioned navigation, no automatic join', async () => {
  const { w } = await setup()
  expect(w.text()).toContain('合成岗位')
  expect(w.find('a[href="/teams/11"]').exists()).toBe(true)
  expect(
    w.find('a[href="/teams/11/positions/DEV/preview?expectedRecruitmentVersion=3"]').exists(),
  ).toBe(true)
  expect(w.text()).toContain('不会发送申请或邀请')
  expect(w.find('input[type="number"]').exists()).toBe(false)
})
it.each([true, false])('empty batch retains correct continuation %s', async (more) => {
  vi.mocked(readCandidates).mockResolvedValue({
    items: [],
    hasMore: more,
    nextCursor: more ? 'abc' : null,
    notice: '待确认',
  })
  const { w } = await setup()
  expect(w.text()).toContain(more ? '本批没有可列出的岗位' : '本次未找到可列出的岗位')
  expect(w.text().includes('继续查看下一批')).toBe(more)
  if (more) {
    await w.get('[aria-label="本批待确认岗位"] button').trigger('click')
    await flushPromises()
    expect(readCandidates).toHaveBeenLastCalledWith({ sort: 'APPROVED_DESC', cursor: 'abc' })
  }
})
it('changing filters discards the previous cursor', async () => {
  const { w, router } = await setup(true, '/account/matching-candidates?cursor=old')
  await w.get('#candidate-category').setValue('ARTS')
  await w.get('#candidate-sort').setValue('DEADLINE_ASC')
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({ sort: 'DEADLINE_ASC', categoryCode: 'ARTS' })
  expect(readCandidates).toHaveBeenLastCalledWith({ sort: 'DEADLINE_ASC', categoryCode: 'ARTS' })
})
it.each([0, 401, 403, 404, 409, 429, 500])(
  'failed refresh %s hides old data without auto retry',
  async (status) => {
    const { w } = await setup()
    vi.mocked(readCandidates).mockRejectedValueOnce(
      new ApiError(status, { code: 'TEST', message: '受控失败' }),
    )
    await w.get('.page-title-row button').trigger('click')
    await flushPromises()
    expect(w.text()).not.toContain('合成岗位')
    expect(readCandidates).toHaveBeenCalledTimes(2)
    if (status === 429) expect(w.text()).toContain('页面不会自动重试')
  },
)
it.each(['account', 'session', 'logout', 'route', 'sport-route', 'unmount'])(
  'late response isolated across %s',
  async (kind) => {
    let resolve!: (v: CandidatePage) => void
    vi.mocked(readCandidates).mockReturnValueOnce(
      new Promise((r) => {
        resolve = r
      }),
    )
    const { w, session, router } = await setup()
    if (kind === 'account') session.user = { ...session.user!, id: '2' }
    if (kind === 'session') session.authGeneration++
    if (kind === 'logout') session.user = null
    if (kind === 'route') await router.push('/account/matching-candidates?categoryCode=ARTS')
    if (kind === 'sport-route')
      await router.push('/account/matching-candidates?categoryCode=SPORTS')
    if (kind === 'unmount') w.unmount()
    await flushPromises()
    resolve({ ...batch(), items: [{ ...batch().items[0]!, teamName: '旧私有结果' }] })
    await flushPromises()
    if (kind !== 'unmount') expect(w.text()).not.toContain('旧私有结果')
  },
)
it('refresh hides previous batch and resolves to the latest empty result', async () => {
  const { w } = await setup()
  let resolve!: (v: CandidatePage) => void
  vi.mocked(readCandidates).mockReturnValueOnce(
    new Promise((r) => {
      resolve = r
    }),
  )
  await w.get('.page-title-row button').trigger('click')
  expect(w.find('[aria-label="正在读取资料"]').exists()).toBe(true)
  resolve({ ...batch(), items: [] })
  await flushPromises()
  expect(w.text()).not.toContain('合成岗位')
})
it('opens a sports deep link with honest scope and the existing versioned navigation', async () => {
  const { w } = await setup(true, '/account/matching-candidates?categoryCode=SPORTS')
  expect(readCandidates).toHaveBeenLastCalledWith({ sort: 'APPROVED_DESC', categoryCode: 'SPORTS' })
  expect(w.text()).toContain('当前读取条件：体育竞技 · 最新审核')
  expect(w.get('[aria-label="体育列表范围"]').text()).toContain('异步合作条件尚未完整支持')
  expect(w.text()).toContain('本地自用版暂不开放电竞')
  expect(w.text()).not.toContain('体育、电竞等领域请先使用普通招募浏览')
  expect(
    w.find('a[href="/teams/11/positions/DEV/preview?expectedRecruitmentVersion=3"]').exists(),
  ).toBe(true)
})
it('applies sports only after confirmation and clears the previous cursor', async () => {
  const { w, router } = await setup(true, '/account/matching-candidates?cursor=old')
  await w.get('#candidate-category').setValue('SPORTS')
  expect(readCandidates).toHaveBeenCalledTimes(1)
  expect(w.text()).toContain('当前读取条件：知识与创作四类（默认）')
  expect(w.find('[aria-label="体育列表范围"]').exists()).toBe(false)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({ sort: 'APPROVED_DESC', categoryCode: 'SPORTS' })
  expect(w.find('[aria-label="体育列表范围"]').exists()).toBe(true)
})
it('continues the applied sports query even when the draft select has changed', async () => {
  vi.mocked(readCandidates).mockResolvedValue({ ...batch(), hasMore: true, nextCursor: 'abc' })
  const { w, router } = await setup(
    true,
    '/account/matching-candidates?categoryCode=SPORTS&sort=DEADLINE_ASC',
  )
  await w.get('#candidate-category').setValue('ARTS')
  await w.get('[aria-label="本批待确认岗位"] button').trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({
    sort: 'DEADLINE_ASC',
    categoryCode: 'SPORTS',
    cursor: 'abc',
  })
  expect(readCandidates).toHaveBeenLastCalledWith({
    sort: 'DEADLINE_ASC',
    categoryCode: 'SPORTS',
    cursor: 'abc',
  })
})
it('returning to the default removes sports and the old cursor', async () => {
  const { w, router } = await setup(
    true,
    '/account/matching-candidates?categoryCode=SPORTS&cursor=old',
  )
  await w.get('#candidate-category').setValue('')
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({ sort: 'APPROVED_DESC' })
  expect(w.find('[aria-label="体育列表范围"]').exists()).toBe(false)
  expect(w.text()).toContain('当前读取条件：知识与创作四类（默认）')
})
it('guest sports links do not request data or display an editable private filter', async () => {
  const { w } = await setup(false, '/account/matching-candidates?categoryCode=SPORTS')
  expect(readCandidates).not.toHaveBeenCalled()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).toContain('登录后继续')
})
it('enabled esports explicitly lists only the selected category without a score', async () => {
  const { esportsEnabled } = await import('../../release/features')
  esportsEnabled.value = true
  try {
    const { w } = await setup(true, '/account/matching-candidates?categoryCode=ESPORTS')
    expect(readCandidates).toHaveBeenLastCalledWith({
      sort: 'APPROVED_DESC',
      categoryCode: 'ESPORTS',
    })
    expect(w.get('#candidate-category').find('option[value="ESPORTS"]').exists()).toBe(true)
    expect(w.text()).toContain('赛季段位')
    expect(w.text()).not.toContain('暂不开放电竞')
    w.unmount()
  } finally {
    esportsEnabled.value = false
  }
})
it('when disabled esports links remain unsupported and never request a private candidate page', async () => {
  const { w } = await setup(true, '/account/matching-candidates?categoryCode=ESPORTS')
  expect(readCandidates).not.toHaveBeenCalled()
  expect(w.text()).toContain('筛选或续查地址无效')
})
