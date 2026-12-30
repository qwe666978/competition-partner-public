import { beforeEach, it, expect, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { mount, flushPromises } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { useInvitationSelection } from './invitation-selection'
import Recommendations from '../../matching/recommendations/RecommendationsPage.vue'
import { readRecommendations } from '../../matching/recommendations/api'
vi.mock('../../matching/recommendations/api', async (original) => ({
  ...(await original<typeof import('../../matching/recommendations/api')>()),
  readRecommendations: vi.fn(),
}))
import { ApiError } from '../../../api/http'
import { invitationApi, type Invitation } from './api'
import { loadOffer } from './offer'
import { teamApi } from '../api'
import { draft, source } from '../recruitment/testFixtures'
import List from './InvitationListPage.vue'
import Detail from './InvitationDetailPage.vue'
import Create from './InvitationCreatePage.vue'
import Settings from './InvitationSettingsPage.vue'
vi.mock('./api', async (original) => ({
  ...(await original<typeof import('./api')>()),
  invitationApi: {
    list: vi.fn(),
    detail: vi.fn(),
    create: vi.fn(),
    respond: vi.fn(),
    settings: vi.fn(),
    saveSettings: vi.fn(),
  },
}))
vi.mock('./offer', () => ({ loadOffer: vi.fn() }))
vi.mock('../api', () => ({ teamApi: { detail: vi.fn() } }))
const item: Invitation = {
  id: '71',
  teamId: '11',
  scopeId: '21',
  inviterId: '1',
  targetUserId: '2',
  currentCaptainId: '1',
  recruitmentVersion: 3,
  positionCode: 'DEV',
  message: '<script>合成邀请</script>',
  state: 'PENDING',
  version: 1,
  createdAt: '2026-11-14T00:00:00Z',
  expiresAt: '2099-01-01T00:00:00Z',
  deadlinePassed: false,
  recruitmentAvailable: true,
  originalCaptainCurrent: true,
  closedAt: null,
  closeReason: null,
}
const offer = {
  offer: {
    team: {
      id: '11',
      scopeId: '21',
      competitionRevisionId: '31',
      recruitmentVersion: 3,
      name: '合成团队',
      goal: '演示',
      capacity: 3,
      memberCount: 1,
      recruitmentDeadline: item.expiresAt,
      cooperationMode: 'ONLINE',
      cityText: null,
      approvedAt: item.createdAt,
    },
    captainPositionCode: 'DEV',
    positions: [{ code: 'DEV', title: '开发', targetCount: 3, requirementsText: null, skills: [] }],
  },
  source,
}
const fail = (status: number) =>
  new ApiError(status, { code: 'TEST', message: `测试错误${status}` })
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(invitationApi.detail).mockResolvedValue({ ...item })
  vi.mocked(invitationApi.list).mockImplementation(async (page) => ({
    items: [{ ...item }],
    page,
    size: 20,
    total: 21,
  }))
  vi.mocked(invitationApi.settings).mockResolvedValue({ enabled: false, version: 0 })
  vi.mocked(invitationApi.saveSettings).mockResolvedValue({ enabled: true, version: 1 })
  vi.mocked(invitationApi.create).mockResolvedValue({
    id: '71',
    teamId: '11',
    state: 'PENDING',
    version: 1,
  })
  vi.mocked(invitationApi.respond).mockResolvedValue({
    id: '71',
    teamId: '11',
    state: 'ACCEPTED',
    version: 2,
  })
  vi.mocked(loadOffer).mockResolvedValue(structuredClone(offer))
  vi.mocked(teamApi.detail).mockResolvedValue({ ...draft.team })
})
async function setup(path = '/account/team-invitations/71', user: string | null = '2') {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (user)
    session.user = {
      id: user,
      email: 'invitation@example.test',
      nickname: '演示用户',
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
      { path: '/account/team-invitations', component: List },
      { path: '/account/team-invitations/:id', component: Detail },
      { path: '/account/invitation-settings', component: Settings },
      { path: '/account/teams/:id/invitations/new', component: Create },
      { path: '/account/teams/:id/recommendations/:code', component: Recommendations },
      { path: '/:pathMatch(.*)*', component: { template: '<p>其他页面</p>' } },
    ],
  })
  await router.push(path)
  await router.isReady()
  const w = mount({ template: '<RouterView />' }, { global: { plugins: [pinia, router] } })
  await flushPromises()
  return { w, session, router }
}
type W = Awaited<ReturnType<typeof setup>>['w']
it('carries a selected recommendation once without URL identity, auto-consent or sending', async () => {
  vi.mocked(readRecommendations).mockResolvedValue({
    items: [
      {
        teamId: '11',
        userId: '292',
        positionCode: 'DEV',
        recruitmentVersion: 3,
        categoryCode: 'TECHNOLOGY',
        teamName: '示例',
        positionTitle: '开发',
        status: 'NEEDS_CONFIRMATION',
        score: null,
        coverage: null,
        parts: [],
        reasons: [],
        missing: [],
        confirmation: '待确认',
        officialEligibility: '资格待确认',
        ruleVersion: 'r1',
        policyVersion: 'p1',
        evaluatedAt: item.createdAt,
      },
    ],
    nextCursor: null,
    hasMore: false,
    evaluatedAt: item.createdAt,
    policyVersion: 'p1',
    notice: '仅测试',
  })
  const { w, router, session } = await setup(
    '/account/teams/11/recommendations/DEV?expectedRecruitmentVersion=3',
    '1',
  )
  await w.get('.recommendation-card button').trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.fullPath).toBe('/account/teams/11/invitations/new')
  expect(w.get('#invite-target').element).toHaveProperty('value', '292')
  expect(w.get('#invite-position').element).toHaveProperty('value', 'DEV')
  expect(w.findAll('input[type=checkbox]:checked')).toHaveLength(0)
  expect(useInvitationSelection().take('11')).toBeUndefined()
  await w.get('form').trigger('submit')
  expect(invitationApi.create).not.toHaveBeenCalled()
  session.user = { ...session.user!, id: '99' }
  await flushPromises()
  expect(w.get('#invite-target').element).toHaveProperty('value', '')
  expect(w.get('#invite-position').element).toHaveProperty('value', '')
  w.unmount()
})
it.each(['version', 'position', 'team', 'identity'])(
  'drops recommendation when %s changes',
  async (change) => {
    const { w, session, router } = await setup('/other', '1')
    useInvitationSelection().choose({
      teamId: change === 'team' ? '18' : '11',
      target: '292',
      position: change === 'position' ? 'OLD' : 'DEV',
      version: change === 'version' ? 2 : 3,
    })
    if (change === 'identity') session.authGeneration++
    await router.push('/account/teams/11/invitations/new')
    await flushPromises()
    expect(w.get('#invite-target').element).toHaveProperty('value', '')
    expect(w.get('#invite-position').element).toHaveProperty('value', '')
    expect(invitationApi.create).not.toHaveBeenCalled()
    w.unmount()
  },
)
it('direction combines with status and survives paging/reset/back', async () => {
  const { w, router } = await setup('/account/team-invitations?status=CLOSED&direction=SENT&page=2')
  expect(invitationApi.list).toHaveBeenLastCalledWith(2, 'CLOSED', 'SENT')
  await w.get('#invitation-direction').setValue('RECEIVED')
  expect(invitationApi.list).toHaveBeenCalledTimes(1)
  expect(w.text()).toContain('我发起的')
  await submit(w)
  expect(router.currentRoute.value.query).toEqual({ status: 'CLOSED', direction: 'RECEIVED' })
  await filterButton(w, '下一页').trigger('click')
  await flushPromises()
  expect(invitationApi.list).toHaveBeenLastCalledWith(2, 'CLOSED', 'RECEIVED')
  await filterButton(w, '重置条件').trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({})
  router.back()
  await flushPromises()
  expect(w.get('#invitation-direction').element).toHaveProperty('value', 'RECEIVED')
  w.unmount()
})
it.each(['', 'received', 'RECEIVED%20', 'SENT&direction=RECEIVED', 'toString'])(
  'invalid direction %s does not read private records',
  async (value) => {
    const { w } = await setup('/account/team-invitations?direction=' + value)
    expect(invitationApi.list).not.toHaveBeenCalled()
    await filterButton(w, '重置条件').trigger('click')
    await flushPromises()
    expect(invitationApi.list).toHaveBeenCalledWith(1, 'ALL')
    w.unmount()
  },
)
it('retry keeps applied direction rather than draft', async () => {
  vi.mocked(invitationApi.list).mockRejectedValueOnce(fail(500))
  const { w } = await setup('/account/team-invitations?direction=MANAGED&status=PENDING')
  await w.get('#invitation-direction').setValue('SENT')
  await filterButton(w, '重新加载').trigger('click')
  await flushPromises()
  expect(invitationApi.list).toHaveBeenLastCalledWith(1, 'PENDING', 'MANAGED')
  w.unmount()
})
it('late direction response cannot replace latest list', async () => {
  let done!: (value: Awaited<ReturnType<typeof invitationApi.list>>) => void
  vi.mocked(invitationApi.list)
    .mockReturnValueOnce(
      new Promise((resolve) => {
        done = resolve
      }),
    )
    .mockResolvedValueOnce({
      items: [{ ...item, id: '99', teamId: '99' }],
      page: 1,
      size: 20,
      total: 1,
    })
  const { w, router } = await setup('/account/team-invitations?direction=SENT')
  await router.push('/account/team-invitations?direction=RECEIVED')
  await flushPromises()
  done({ items: [item], page: 1, size: 20, total: 1 })
  await flushPromises()
  expect(w.text()).toContain('团队 #99')
  expect(w.text()).not.toContain('团队 #11')
  w.unmount()
})
it('direction-only empty group explains no matches', async () => {
  vi.mocked(invitationApi.list).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  const { w } = await setup('/account/team-invitations?direction=MANAGED')
  expect(w.text()).toContain('没有符合条件的邀请')
  expect(w.text()).toContain('分类可能重叠')
  w.unmount()
})
it('identity change clears direction and status', async () => {
  const { w, session, router } = await setup(
    '/account/team-invitations?direction=SENT&status=CLOSED&page=2',
  )
  session.user = { ...session.user!, id: '3' }
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({})
  expect(w.get('#invitation-direction').element).toHaveProperty('value', 'ALL')
  expect(invitationApi.list).toHaveBeenLastCalledWith(1, 'ALL')
  w.unmount()
})
it('guest cannot read a direction bookmark', async () => {
  const { w } = await setup('/account/team-invitations?direction=RECEIVED', null)
  expect(invitationApi.list).not.toHaveBeenCalled()
  expect(w.get('fieldset').attributes('disabled')).toBeDefined()
  w.unmount()
})
async function confirm(w: W, action = 'accept') {
  if (w.find('#invite-target').exists()) {
    await w.get('#invite-target').setValue('2')
    await w.get('select').setValue('DEV')
    await w.get('textarea').setValue(' 明确邀请 ')
  } else {
    if (w.find('select').exists()) await w.get('select').setValue(action)
    await w.get('textarea').setValue(' 明确回应 ')
  }
  for (const box of w.findAll('input[type=checkbox]')) await box.setValue(true)
}
async function submit(w: W) {
  await w.get('form').trigger('submit')
  await flushPromises()
}
async function refresh(w: W) {
  await w
    .findAll('button')
    .find((b) => b.text().startsWith('重新读取'))!
    .trigger('click')
  await flushPromises()
}
it.each([
  '/account/team-invitations',
  '/account/team-invitations/71',
  '/account/invitation-settings',
  '/account/teams/11/invitations/new',
])('guest cannot read %s', async (path) => {
  const { w } = await setup(path, null)
  expect(w.text()).toContain('登录后继续')
  expect(invitationApi.detail).not.toHaveBeenCalled()
  expect(invitationApi.list).not.toHaveBeenCalled()
  expect(invitationApi.settings).not.toHaveBeenCalled()
  expect(teamApi.detail).not.toHaveBeenCalled()
  w.unmount()
})
it('private pagination and empty states', async () => {
  const { w } = await setup('/account/team-invitations')
  expect(w.text()).toContain('本人收到')
  await w
    .findAll('button')
    .find((b) => b.text() === '下一页')!
    .trigger('click')
  await flushPromises()
  expect(invitationApi.list).toHaveBeenLastCalledWith(2, 'ALL')
  w.unmount()
  vi.mocked(invitationApi.list).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  const next = await setup('/account/team-invitations')
  expect(next.w.text()).toContain('本页没有组队邀请')
  next.w.unmount()
})
function filterButton(w: W, name: string) {
  return w.findAll('button').find((b) => b.text() === name)!
}
it('loads status and page from the URL and preserves the status when paginating', async () => {
  const { w, router } = await setup('/account/team-invitations?status=CLOSED')
  expect(invitationApi.list).toHaveBeenLastCalledWith(1, 'CLOSED')
  expect(w.get<HTMLSelectElement>('select').element.value).toBe('CLOSED')
  await filterButton(w, '下一页').trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({ status: 'CLOSED', page: '2' })
  expect(invitationApi.list).toHaveBeenLastCalledWith(2, 'CLOSED')
  w.unmount()
})
it('keeps draft selection separate until apply, then resets page to one', async () => {
  const { w, router } = await setup('/account/team-invitations?status=CLOSED&page=2')
  await w.get('select').setValue('OVERDUE')
  expect(w.text()).toContain('已应用：已结案')
  expect(invitationApi.list).toHaveBeenCalledTimes(1)
  await w.get('.invitation-filters').trigger('submit')
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({ status: 'OVERDUE' })
  expect(invitationApi.list).toHaveBeenLastCalledWith(1, 'OVERDUE')
  expect(w.text()).toContain('已应用：截止已过、尚未结案')
  w.unmount()
})
it('refresh uses applied conditions and reset clears both URL and draft', async () => {
  const { w, router } = await setup('/account/team-invitations?status=PENDING&page=2')
  await w.get('select').setValue('CLOSED')
  await filterButton(w, '刷新邀请记录').trigger('click')
  await flushPromises()
  expect(invitationApi.list).toHaveBeenLastCalledWith(2, 'PENDING')
  await filterButton(w, '重置条件').trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({})
  expect(w.get<HTMLSelectElement>('select').element.value).toBe('ALL')
  expect(invitationApi.list).toHaveBeenLastCalledWith(1, 'ALL')
  w.unmount()
})
it('browser back restores applied state and requests the old filter again', async () => {
  const { w, router } = await setup('/account/team-invitations?status=PENDING')
  await w.get('select').setValue('CLOSED')
  await w.get('.invitation-filters').trigger('submit')
  await flushPromises()
  router.back()
  await flushPromises()
  expect(w.get<HTMLSelectElement>('select').element.value).toBe('PENDING')
  expect(invitationApi.list).toHaveBeenLastCalledWith(1, 'PENDING')
  w.unmount()
})
it('invalid URL performs no list request and can be repaired with reset', async () => {
  const { w } = await setup('/account/team-invitations?status=CLOSED&status=ALL')
  expect(invitationApi.list).not.toHaveBeenCalled()
  expect(w.text()).toContain('请重置条件')
  await filterButton(w, '重置条件').trigger('click')
  await flushPromises()
  expect(invitationApi.list).toHaveBeenLastCalledWith(1, 'ALL')
  w.unmount()
})
it('a filtered empty page explains no match instead of no account history', async () => {
  vi.mocked(invitationApi.list).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  const { w } = await setup('/account/team-invitations?status=OVERDUE')
  expect(w.text()).toContain('没有符合条件的邀请')
  expect(w.text()).toContain('不会自动结案')
  expect(w.text()).not.toContain('本页没有组队邀请')
  w.unmount()
})
it('ignores old list results after changing the filter', async () => {
  let resolve!: (value: Awaited<ReturnType<typeof invitationApi.list>>) => void
  vi.mocked(invitationApi.list)
    .mockReturnValueOnce(
      new Promise((done) => {
        resolve = done
      }),
    )
    .mockResolvedValueOnce({
      items: [{ ...item, id: '99', teamId: '99' }],
      page: 1,
      size: 20,
      total: 1,
    })
  const { w, router } = await setup('/account/team-invitations')
  await router.push('/account/team-invitations?status=CLOSED')
  await flushPromises()
  resolve({ items: [item], page: 1, size: 20, total: 1 })
  await flushPromises()
  expect(w.text()).toContain('团队 #99')
  expect(w.text()).not.toContain('团队 #11')
  w.unmount()
})
it('does not read filtered private histories for guests', async () => {
  const { w } = await setup('/account/team-invitations?status=OVERDUE', null)
  expect(invitationApi.list).not.toHaveBeenCalled()
  expect(w.text()).toContain('登录后继续')
  expect(w.get('fieldset').attributes('disabled')).toBeDefined()
  w.unmount()
})
it('initial session restoration preserves a bookmarked filter and page', async () => {
  const { w, router, session } = await setup('/account/team-invitations?status=CLOSED&page=2', null)
  session.user = { id: '2', roles: ['USER'] } as NonNullable<typeof session.user>
  session.authGeneration++
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({ status: 'CLOSED', page: '2' })
  expect(w.get<HTMLSelectElement>('select').element.value).toBe('CLOSED')
  expect(invitationApi.list).toHaveBeenLastCalledWith(2, 'CLOSED')
  w.unmount()
})
it('a real identity change clears the prior applied filter and page', async () => {
  const { w, router, session } = await setup('/account/team-invitations?status=OVERDUE&page=2')
  session.user = { ...session.user!, id: '3' }
  session.authGeneration++
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({})
  expect(w.get<HTMLSelectElement>('select').element.value).toBe('ALL')
  expect(invitationApi.list).toHaveBeenLastCalledWith(1, 'ALL')
  w.unmount()
})
it('retries a failed filter using applied URL conditions rather than the unsubmitted selection', async () => {
  vi.mocked(invitationApi.list).mockRejectedValueOnce(
    new ApiError(503, { code: 'UNAVAILABLE', message: '临时读取失败' }),
  )
  const { w } = await setup('/account/team-invitations?status=OVERDUE&page=2')
  expect(w.text()).toContain('临时读取失败')
  await w.get('select').setValue('CLOSED')
  await filterButton(w, '重新加载').trigger('click')
  await flushPromises()
  expect(invitationApi.list).toHaveBeenLastCalledWith(2, 'OVERDUE')
  expect(w.text()).toContain('已应用：截止已过、尚未结案')
  w.unmount()
})
it('settings default off requires changed choice and explicit confirmation, no profile visibility change', async () => {
  const { w } = await setup('/account/invitation-settings')
  expect(w.get('input').element).toHaveProperty('checked', false)
  await submit(w)
  expect(invitationApi.saveSettings).not.toHaveBeenCalled()
  await w.findAll('input')[0]!.setValue(true)
  await submit(w)
  expect(invitationApi.saveSettings).not.toHaveBeenCalled()
  await w.findAll('input')[1]!.setValue(true)
  await submit(w)
  expect(invitationApi.saveSettings).toHaveBeenCalledWith({ expectedVersion: 0, enabled: true })
  expect(w.text()).toContain('操作已保存')
  w.unmount()
})
it('settings conflict requires fresh read and reconfirmation', async () => {
  vi.mocked(invitationApi.saveSettings).mockRejectedValueOnce(fail(409))
  const { w } = await setup('/account/invitation-settings')
  await w.findAll('input')[0]!.setValue(true)
  await w.findAll('input')[1]!.setValue(true)
  await submit(w)
  await submit(w)
  expect(invitationApi.saveSettings).toHaveBeenCalledTimes(1)
  await refresh(w)
  expect(w.findAll('input')[1]!.element).toHaveProperty('checked', false)
  w.unmount()
})
it('captain creates with reviewed snapshot, selected position, both confirmations and string target id', async () => {
  const { w } = await setup('/account/teams/11/invitations/new', '1')
  await submit(w)
  expect(invitationApi.create).not.toHaveBeenCalled()
  await confirm(w)
  await submit(w)
  expect(invitationApi.create).toHaveBeenCalledWith(
    '11',
    {
      targetUserId: '2',
      expectedRecruitmentVersion: 3,
      positionCode: 'DEV',
      message: '明确邀请',
      eligibilityAcknowledged: true,
    },
    expect.any(String),
  )
  expect(w.text()).toContain('邀请已记录')
  w.unmount()
})
it.each(['0', '9223372036854775808', '1', 'x'])(
  'invalid or self target %s does not write',
  async (target) => {
    const { w } = await setup('/account/teams/11/invitations/new', '1')
    await confirm(w)
    await w.get('#invite-target').setValue(target)
    for (const box of w.findAll('input[type=checkbox]')) await box.setValue(true)
    await submit(w)
    expect(invitationApi.create).not.toHaveBeenCalled()
    w.unmount()
  },
)
it('recipient accepts explicit original versions and both declarations', async () => {
  const { w } = await setup()
  expect(w.text()).toContain('<script>合成邀请</script>')
  expect(w.find('script').exists()).toBe(false)
  await submit(w)
  expect(invitationApi.respond).not.toHaveBeenCalled()
  await confirm(w)
  vi.mocked(invitationApi.detail).mockResolvedValue({ ...item, state: 'ACCEPTED', version: 2 })
  await submit(w)
  expect(invitationApi.respond).toHaveBeenCalledWith(
    '71',
    'accept',
    {
      expectedVersion: 1,
      expectedRecruitmentVersion: 3,
      reason: '明确回应',
      eligibilityAcknowledged: true,
      confirmed: true,
    },
    expect.any(String),
  )
  expect(w.text()).toContain('站内入队已完成')
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it.each([
  ['1', 'withdraw'],
  ['2', 'reject'],
])('%s can %s without acceptance declarations', async (user, action) => {
  const { w } = await setup(undefined, user)
  await confirm(w, action)
  await submit(w)
  expect(invitationApi.respond).toHaveBeenCalledWith(
    '71',
    action,
    { expectedVersion: 1, reason: '明确回应' },
    expect.any(String),
  )
  w.unmount()
})
it.each([
  { deadlinePassed: true },
  { recruitmentAvailable: false },
  { originalCaptainCurrent: false },
])('changed invitation %j disables acceptance but permits rejection', async (patch) => {
  vi.mocked(invitationApi.detail).mockResolvedValue({ ...item, ...patch })
  const { w } = await setup()
  expect(w.get('option[value=accept]').attributes('disabled')).toBeDefined()
  await confirm(w, 'reject')
  await submit(w)
  expect(invitationApi.respond).toHaveBeenCalledTimes(1)
  w.unmount()
})
it('unavailable current offer retains own history but forbids accept', async () => {
  vi.mocked(loadOffer).mockRejectedValue(fail(404))
  const { w } = await setup()
  expect(w.text()).toContain('当前招募暂不可读取')
  expect(w.get('option[value=accept]').attributes('disabled')).toBeDefined()
  await confirm(w, 'reject')
  await submit(w)
  expect(invitationApi.respond).toHaveBeenCalledTimes(1)
  w.unmount()
})
it('new reviewed snapshot is not silent consent to old invitation', async () => {
  vi.mocked(loadOffer).mockResolvedValue({
    ...offer,
    offer: { ...offer.offer, team: { ...offer.offer.team, recruitmentVersion: 4 } },
  })
  const { w } = await setup()
  expect(w.get('option[value=accept]').attributes('disabled')).toBeDefined()
  w.unmount()
})
it.each([401, 403, 404])('read %s hides private message', async (status) => {
  vi.mocked(invitationApi.detail).mockRejectedValue(fail(status))
  const { w } = await setup()
  expect(w.text()).not.toContain('合成邀请')
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it.each([401, 403])('context auth %s hides private invitation', async (status) => {
  vi.mocked(loadOffer).mockRejectedValue(fail(status))
  const { w } = await setup()
  expect(w.text()).not.toContain('合成邀请')
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it.each([401, 403, 404])('write %s hides private content', async (status) => {
  vi.mocked(invitationApi.respond).mockRejectedValue(fail(status))
  const { w } = await setup()
  await confirm(w)
  await submit(w)
  expect(w.text()).not.toContain('合成邀请')
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it.each(['create', 'accept'])(
  'uncertain %s retries exact original key and body',
  async (action) => {
    const fn =
      action === 'create' ? vi.mocked(invitationApi.create) : vi.mocked(invitationApi.respond)
    fn.mockRejectedValueOnce(fail(0))
    const { w } = await setup(
      action === 'create' ? '/account/teams/11/invitations/new' : undefined,
      action === 'create' ? '1' : '2',
    )
    await confirm(w)
    await submit(w)
    await submit(w)
    expect(fn.mock.calls[0]).toEqual(fn.mock.calls[1])
    w.unmount()
  },
)
it('409 locks writes until reread and resets confirmations', async () => {
  vi.mocked(invitationApi.respond).mockRejectedValueOnce(fail(409))
  const { w } = await setup()
  await confirm(w)
  await submit(w)
  await submit(w)
  expect(invitationApi.respond).toHaveBeenCalledTimes(1)
  await refresh(w)
  for (const box of w.findAll('input[type=checkbox]'))
    expect(box.element).toHaveProperty('checked', false)
  w.unmount()
})
it('saved write plus reload failure never offers duplicate submit', async () => {
  const { w } = await setup()
  await confirm(w)
  vi.mocked(invitationApi.detail).mockRejectedValue(fail(0))
  await submit(w)
  expect(w.text()).toContain('操作已保存，但最新记录未读取')
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it.each(['identity', 'route'])('late response cannot leak across %s', async (change) => {
  let done!: (v: Awaited<ReturnType<typeof invitationApi.respond>>) => void
  vi.mocked(invitationApi.respond).mockReturnValueOnce(
    new Promise((resolve) => {
      done = resolve
    }),
  )
  const { w, session, router } = await setup()
  await confirm(w)
  await submit(w)
  if (change === 'identity') session.user = { ...session.user!, id: '3' }
  else await router.push('/account/team-invitations/72')
  await flushPromises()
  done({ id: '71', teamId: '11', state: 'ACCEPTED', version: 2 })
  await flushPromises()
  expect(w.text()).not.toContain('操作已保存')
  w.unmount()
})
it('overlong reason cannot bypass handler', async () => {
  const { w } = await setup()
  await confirm(w)
  await w.get('textarea').setValue('长'.repeat(801))
  for (const box of w.findAll('input')) await box.setValue(true)
  await submit(w)
  expect(invitationApi.respond).not.toHaveBeenCalled()
  w.unmount()
})
