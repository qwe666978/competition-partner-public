import { beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { mount, flushPromises } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { applicationApi, type Application } from './api'
import { publicRecruitmentApi } from '../public/api'
import { detail } from '../public/testFixtures'
import Create from './ApplicationCreatePage.vue'
import List from './ApplicationListPage.vue'
import Detail from './ApplicationDetailPage.vue'
vi.mock('./api', async (original) => ({
  ...(await original<typeof import('./api')>()),
  applicationApi: { submit: vi.fn(), list: vi.fn(), detail: vi.fn(), withdraw: vi.fn() },
}))
vi.mock('../public/api', () => ({ publicRecruitmentApi: { detail: vi.fn() } }))
const item: Application = {
  id: '51',
  teamId: '11',
  scopeId: '21',
  recruitmentVersion: 3,
  positionCode: 'DESIGN',
  message: '演示申请（非真实）',
  state: 'PENDING',
  version: 1,
  createdAt: '2026-11-13T00:00:00Z',
  expiresAt: '2099-01-01T00:00:00Z',
  deadlinePassed: false,
  recruitmentAvailable: true,
  recruitmentCurrent: true,
  closedAt: null,
  closeReason: null,
}
it('keeps current recruitment browsing distinct from an obsolete request and still allows withdrawal', async () => {
  vi.mocked(applicationApi.detail).mockResolvedValue({ ...item, recruitmentCurrent: false })
  const { w } = await setup('/account/team-applications/51')
  expect(w.text()).toContain('原申请对应的招募当前不可用于入队')
  expect(w.find('a[href="/teams/11"]').exists()).toBe(true)
  expect(w.find('form').exists()).toBe(true)
  expect(w.text()).toContain('先撤回本次意向，再核对新版岗位并主动申请')
  w.unmount()
})
it('does not present a missing availability flag as confirmed current recruitment', async () => {
  vi.mocked(applicationApi.detail).mockResolvedValue({
    ...item,
    recruitmentCurrent: undefined,
  } as unknown as Application)
  const { w } = await setup('/account/team-applications/51')
  expect(w.text()).toContain('尚未确认原申请版本是否仍可用')
  expect(w.find('form').exists()).toBe(true)
  w.unmount()
})
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(publicRecruitmentApi.detail).mockResolvedValue(structuredClone(detail))
  vi.mocked(applicationApi.detail).mockResolvedValue({ ...item })
  vi.mocked(applicationApi.list).mockImplementation(async (page) => ({
    items: [{ ...item }],
    page,
    size: 20,
    total: 21,
  }))
  vi.mocked(applicationApi.submit).mockResolvedValue({
    id: '51',
    teamId: '11',
    version: 1,
    state: 'PENDING',
  })
  vi.mocked(applicationApi.withdraw).mockResolvedValue({
    id: '51',
    teamId: '11',
    version: 2,
    state: 'WITHDRAWN',
  })
})
async function setup(path = '/teams/11/apply', signedIn = true) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (signedIn)
    session.user = {
      id: '1',
      email: 'illustration@example.test',
      nickname: '演示',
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
      { path: '/teams/:id/apply', component: Create },
      { path: '/account/team-applications', component: List },
      { path: '/account/team-applications/:id', component: Detail },
      { path: '/:pathMatch(.*)*', component: { template: '<p>其他页面</p>' } },
    ],
  })
  await router.push(path)
  await router.isReady()
  const w = mount({ template: '<RouterView />' }, { global: { plugins: [pinia, router] } })
  await flushPromises()
  return { w, router, session }
}
type W = Awaited<ReturnType<typeof setup>>['w']
it.each([
  ['ACCEPTED', '站内入队记录'],
  ['INVALIDATED', '失效记录'],
])('shows %s as a closed history without withdrawal', async (state, label) => {
  vi.mocked(applicationApi.detail).mockResolvedValue({
    ...item,
    state,
    version: 2,
    closedAt: '2026-11-13T00:01:00Z',
    closeReason: '站内处理记录（演示）',
  })
  const { w } = await setup('/account/team-applications/51')
  expect(w.text()).toContain(label)
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it('rejected intent displays the decision reason and no withdrawal action', async () => {
  vi.mocked(applicationApi.detail).mockResolvedValue({
    ...item,
    state: 'REJECTED',
    version: 2,
    closedAt: '2026-11-13T00:01:00Z',
    closeReason: '岗位安排不适合（演示）',
  })
  const { w } = await setup('/account/team-applications/51')
  expect(w.text()).toContain('已拒绝')
  expect(w.text()).toContain('拒绝记录')
  expect(w.text()).toContain('岗位安排不适合')
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it('rereading a new content version requires fresh consent and clears removed roles', async () => {
  const { w } = await setup()
  await fill(w)
  vi.mocked(publicRecruitmentApi.detail).mockResolvedValue({
    ...detail,
    team: { ...detail.team, recruitmentVersion: 4 },
    positions: [],
  })
  await button(w, '重新核对招募').trigger('click')
  await flushPromises()
  expect(w.get('input').element.checked).toBe(false)
  expect(w.get('select').element.value).toBe('')
  expect(applicationApi.submit).not.toHaveBeenCalled()
  w.unmount()
})
it('pending submission prevents duplicate clicks and edits until the server responds', async () => {
  let resolve!: (value: { id: string; teamId: string; version: number; state: string }) => void
  vi.mocked(applicationApi.submit).mockReturnValue(
    new Promise((ok) => {
      resolve = ok
    }),
  )
  const { w } = await setup()
  await fill(w)
  await w.get('form').trigger('submit')
  await w.get('form').trigger('submit')
  expect(applicationApi.submit).toHaveBeenCalledTimes(1)
  expect(w.get('fieldset').attributes('disabled')).toBeDefined()
  resolve({ id: '51', teamId: '11', version: 1, state: 'PENDING' })
  await flushPromises()
  w.unmount()
})
const button = (w: W, text: string) => w.findAll('button').find((b) => b.text() === text)!
async function fill(w: W) {
  await w.get('select').setValue('DESIGN')
  await w.get('textarea').setValue('愿意负责设计')
  await w.get('input[type=checkbox]').setValue(true)
}
it('guests cannot read or submit a private application form', async () => {
  const { w } = await setup('/teams/11/apply', false)
  expect(w.text()).toContain('登录后继续')
  expect(publicRecruitmentApi.detail).not.toHaveBeenCalled()
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it('submits reviewed version, selected role and explicit consent then shows receipt', async () => {
  const { w } = await setup()
  expect(button(w, '提交申请意向').attributes('disabled')).toBeDefined()
  await fill(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(applicationApi.submit).toHaveBeenCalledWith(
    '11',
    {
      expectedRecruitmentVersion: 3,
      positionCode: 'DESIGN',
      message: '愿意负责设计',
      eligibilityAcknowledged: true,
    },
    expect.any(String),
  )
  expect(w.find('a[href="/account/team-applications/51"]').exists()).toBe(true)
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it('uncertain submit retries reuse the key and keep the message', async () => {
  vi.mocked(applicationApi.submit).mockRejectedValueOnce(
    new ApiError(0, { code: 'NETWORK_ERROR', message: '断网' }),
  )
  const { w } = await setup()
  await fill(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.get('textarea').element.value).toBe('愿意负责设计')
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(vi.mocked(applicationApi.submit).mock.calls[0]![2]).toBe(
    vi.mocked(applicationApi.submit).mock.calls[1]![2],
  )
  w.unmount()
})
it.each([401, 403, 404, 409])(
  'write %i blocks another submit until reread and reconsent',
  async (status) => {
    vi.mocked(applicationApi.submit).mockRejectedValue(
      new ApiError(status, { code: 'CONFLICT', message: '需要核对' }),
    )
    const { w } = await setup()
    await fill(w)
    await w.get('form').trigger('submit')
    await flushPromises()
    expect(w.get('fieldset').attributes('disabled')).toBeDefined()
    await button(w, '重新核对招募').trigger('click')
    await flushPromises()
    expect(w.get('input').element.checked).toBe(false)
    w.unmount()
  },
)
it('late submission response after logout cannot reveal a receipt', async () => {
  let resolve!: (value: { id: string; teamId: string; version: number; state: string }) => void
  vi.mocked(applicationApi.submit).mockReturnValue(
    new Promise((ok) => {
      resolve = ok
    }),
  )
  const { w, session } = await setup()
  await fill(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  session.user = null
  await flushPromises()
  resolve({ id: '51', teamId: '11', version: 1, state: 'PENDING' })
  await flushPromises()
  expect(w.text()).toContain('登录后继续')
  expect(w.text()).not.toContain('申请已记录')
  w.unmount()
})
it('private list paginates and discards data on logout', async () => {
  const { w, session } = await setup('/account/team-applications')
  await button(w, '下一页').trigger('click')
  await flushPromises()
  expect(applicationApi.list).toHaveBeenLastCalledWith(2, 'ALL')
  session.user = null
  await flushPromises()
  expect(w.text()).not.toContain('申请 #51')
  w.unmount()
})
it('empty application history leads directly to recruiting teams', async () => {
  vi.mocked(applicationApi.list).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  const { w } = await setup('/account/team-applications')
  expect(w.text()).toContain('暂无申请记录')
  expect(w.get('a[href="/teams"]').text()).toBe('寻找队伍')
  expect(w.find('a[href="/competitions"]').exists()).toBe(false)
  expect(w.find('.draft-pagination').exists()).toBe(false)
  w.unmount()
})
it('loads status and page from the URL and preserves the status when paginating', async () => {
  const { w, router } = await setup('/account/team-applications?status=CLOSED')
  expect(applicationApi.list).toHaveBeenLastCalledWith(1, 'CLOSED')
  expect(w.get<HTMLSelectElement>('select').element.value).toBe('CLOSED')
  await button(w, '下一页').trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({ status: 'CLOSED', page: '2' })
  expect(applicationApi.list).toHaveBeenLastCalledWith(2, 'CLOSED')
  w.unmount()
})
it('keeps draft selection separate until apply, then resets page to one', async () => {
  const { w, router } = await setup('/account/team-applications?status=CLOSED&page=2')
  await w.get('select').setValue('OVERDUE')
  expect(w.text()).toContain('已应用：已结案')
  expect(applicationApi.list).toHaveBeenCalledTimes(1)
  await w.get('.application-filters').trigger('submit')
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({ status: 'OVERDUE' })
  expect(applicationApi.list).toHaveBeenLastCalledWith(1, 'OVERDUE')
  expect(w.text()).toContain('已应用：截止已过、尚未结案')
  w.unmount()
})
it('refresh uses applied conditions and reset clears both URL and draft', async () => {
  const { w, router } = await setup('/account/team-applications?status=PENDING&page=2')
  await w.get('select').setValue('CLOSED')
  await button(w, '刷新申请记录').trigger('click')
  await flushPromises()
  expect(applicationApi.list).toHaveBeenLastCalledWith(2, 'PENDING')
  await button(w, '重置条件').trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({})
  expect(w.get<HTMLSelectElement>('select').element.value).toBe('ALL')
  expect(applicationApi.list).toHaveBeenLastCalledWith(1, 'ALL')
  w.unmount()
})
it('browser back restores applied state and requests the old filter again', async () => {
  const { w, router } = await setup('/account/team-applications?status=PENDING')
  await w.get('select').setValue('CLOSED')
  await w.get('.application-filters').trigger('submit')
  await flushPromises()
  router.back()
  await flushPromises()
  expect(w.get<HTMLSelectElement>('select').element.value).toBe('PENDING')
  expect(applicationApi.list).toHaveBeenLastCalledWith(1, 'PENDING')
  w.unmount()
})
it('invalid URL performs no list request and can be repaired with reset', async () => {
  const { w } = await setup('/account/team-applications?status=CLOSED&status=ALL')
  expect(applicationApi.list).not.toHaveBeenCalled()
  expect(w.text()).toContain('请重置条件')
  await button(w, '重置条件').trigger('click')
  await flushPromises()
  expect(applicationApi.list).toHaveBeenLastCalledWith(1, 'ALL')
  w.unmount()
})
it('a filtered empty page explains no match instead of no account history', async () => {
  vi.mocked(applicationApi.list).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  const { w } = await setup('/account/team-applications?status=OVERDUE')
  expect(w.text()).toContain('没有符合条件的申请')
  expect(w.text()).toContain('不会自动结案')
  expect(w.text()).not.toContain('暂无申请记录')
  w.unmount()
})
it('ignores old list results after changing the filter', async () => {
  let resolve!: (value: Awaited<ReturnType<typeof applicationApi.list>>) => void
  vi.mocked(applicationApi.list)
    .mockReturnValueOnce(
      new Promise((done) => {
        resolve = done
      }),
    )
    .mockResolvedValueOnce({ items: [{ ...item, id: '99' }], page: 1, size: 20, total: 1 })
  const { w, router } = await setup('/account/team-applications')
  await router.push('/account/team-applications?status=CLOSED')
  await flushPromises()
  resolve({ items: [item], page: 1, size: 20, total: 1 })
  await flushPromises()
  expect(w.text()).toContain('申请 #99')
  expect(w.text()).not.toContain('申请 #51')
  w.unmount()
})
it('does not read filtered private histories for guests', async () => {
  const { w } = await setup('/account/team-applications?status=OVERDUE', false)
  expect(applicationApi.list).not.toHaveBeenCalled()
  expect(w.text()).toContain('登录后继续')
  expect(w.get('fieldset').attributes('disabled')).toBeDefined()
  w.unmount()
})
it('initial session restoration preserves a bookmarked filter and page', async () => {
  const { w, router, session } = await setup(
    '/account/team-applications?status=CLOSED&page=2',
    false,
  )
  session.user = { id: '1', roles: ['USER'] } as NonNullable<typeof session.user>
  session.authGeneration++
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({ status: 'CLOSED', page: '2' })
  expect(w.get<HTMLSelectElement>('select').element.value).toBe('CLOSED')
  expect(applicationApi.list).toHaveBeenLastCalledWith(2, 'CLOSED')
  w.unmount()
})
it('a real identity change clears the prior applied filter and page', async () => {
  const { w, router, session } = await setup('/account/team-applications?status=OVERDUE&page=2')
  session.user = { ...session.user!, id: '2' }
  session.authGeneration++
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({})
  expect(w.get<HTMLSelectElement>('select').element.value).toBe('ALL')
  expect(applicationApi.list).toHaveBeenLastCalledWith(1, 'ALL')
  w.unmount()
})
it('retries a failed filter using applied URL conditions rather than the unsubmitted selection', async () => {
  vi.mocked(applicationApi.list).mockRejectedValueOnce(
    new ApiError(503, { code: 'UNAVAILABLE', message: '临时读取失败' }),
  )
  const { w } = await setup('/account/team-applications?status=OVERDUE&page=2')
  expect(w.text()).toContain('临时读取失败')
  await w.get('select').setValue('CLOSED')
  await button(w, '重新加载').trigger('click')
  await flushPromises()
  expect(applicationApi.list).toHaveBeenLastCalledWith(2, 'OVERDUE')
  expect(w.text()).toContain('已应用：截止已过、尚未结案')
  w.unmount()
})
it('expired hidden recruitment retains history and permits withdrawal', async () => {
  vi.mocked(applicationApi.detail).mockResolvedValue({
    ...item,
    deadlinePassed: true,
    recruitmentAvailable: false,
  })
  const { w } = await setup('/account/team-applications/51')
  expect(w.text()).toContain('截止已过，尚未自动结案')
  expect(w.find('a[href="/teams/11"]').exists()).toBe(false)
  await w.get('textarea').setValue('时间变更')
  await w.get('input').setValue(true)
  vi.mocked(applicationApi.detail).mockResolvedValue({
    ...item,
    state: 'WITHDRAWN',
    version: 2,
    closeReason: '时间变更',
  })
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(applicationApi.withdraw).toHaveBeenCalledWith(
    '51',
    { expectedVersion: 1, reason: '时间变更' },
    expect.any(String),
  )
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it('withdrawal uncertain retry preserves its operation key', async () => {
  vi.mocked(applicationApi.withdraw).mockRejectedValueOnce(
    new ApiError(0, { code: 'NETWORK_ERROR', message: '断网' }),
  )
  const { w } = await setup('/account/team-applications/51')
  await w.get('textarea').setValue('无法合作')
  await w.get('input').setValue(true)
  await w.get('form').trigger('submit')
  await flushPromises()
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(vi.mocked(applicationApi.withdraw).mock.calls[0]![2]).toBe(
    vi.mocked(applicationApi.withdraw).mock.calls[1]![2],
  )
  w.unmount()
})
it('unknown/terminal request states offer no withdrawal', async () => {
  vi.mocked(applicationApi.detail).mockResolvedValue({ ...item, state: 'FUTURE' })
  const { w } = await setup('/account/team-applications/51')
  expect(w.text()).toContain('状态待确认')
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it('private 404 hides old content after rereading', async () => {
  const { w } = await setup('/account/team-applications/51')
  vi.mocked(applicationApi.detail).mockRejectedValue(
    new ApiError(404, { code: 'NOT_FOUND', message: '不可访问' }),
  )
  await button(w, '重新读取申请').trigger('click')
  await flushPromises()
  expect(w.text()).not.toContain(item.message)
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
