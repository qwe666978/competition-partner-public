import { beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { mount, flushPromises } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { teamApi } from '../api'
import { captainApplicationApi, type CaptainApplicationDetail } from './captainApi'
import List from './CaptainApplicationListPage.vue'
import Detail from './CaptainApplicationDetailPage.vue'
vi.mock('./captainApi', () => ({
  captainApplicationApi: { list: vi.fn(), detail: vi.fn(), reject: vi.fn(), approve: vi.fn() },
}))
vi.mock('../api', () => ({ teamApi: { detail: vi.fn() } }))
const detail: CaptainApplicationDetail = {
  recruitmentCurrent: true,
  application: {
    id: '51',
    teamId: '11',
    recruitmentVersion: 3,
    positionCode: 'P_ab12',
    positionTitle: '设计协作（演示）',
    state: 'PENDING',
    version: 1,
    createdAt: '2026-11-13T00:00:00Z',
    expiresAt: '2099-01-01T00:00:00Z',
    deadlinePassed: false,
    closedAt: null,
  },
  message: '演示申请理由，不是真实用户',
  closeReason: null,
}
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(teamApi.detail).mockResolvedValue({ lifecycle: 'ACTIVE' } as Awaited<
    ReturnType<typeof teamApi.detail>
  >)
  vi.mocked(captainApplicationApi.reject).mockResolvedValue({
    id: '51',
    teamId: '11',
    version: 2,
    state: 'REJECTED',
  })
  vi.mocked(captainApplicationApi.detail).mockResolvedValue(structuredClone(detail))
  vi.mocked(captainApplicationApi.list).mockImplementation(async (_team, page) => ({
    items: [structuredClone(detail.application)],
    page,
    size: 20,
    total: 21,
  }))
})
async function setup(path = '/account/teams/11/applications', signedIn = true) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (signedIn)
    session.user = {
      id: '1',
      email: 'captain-ui@example.test',
      nickname: '演示队长',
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
      { path: '/account/teams/:id/applications', component: List },
      { path: '/account/teams/:id/applications/:request', component: Detail },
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
])('captain reads %s without a refusal form', async (state, label) => {
  vi.mocked(captainApplicationApi.detail).mockResolvedValue({
    ...detail,
    application: { ...detail.application, state, version: 2, closedAt: '2026-11-13T00:01:00Z' },
    closeReason: '站内处理记录（演示）',
  })
  const { w } = await setup('/account/teams/11/applications/51')
  expect(w.text()).toContain(label)
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
async function fillReject(w: W) {
  await w.get('textarea').setValue('本次岗位安排不适合')
  await w.get('input[type=checkbox]').setValue(true)
}
it('requires a reason and explicit confirmation then saves the current request version', async () => {
  const { w } = await setup('/account/teams/11/applications/51')
  expect(button(w, '确认拒绝申请').attributes('disabled')).toBeDefined()
  await fillReject(w)
  vi.mocked(captainApplicationApi.detail).mockResolvedValue({
    ...detail,
    application: { ...detail.application, state: 'REJECTED', version: 2 },
    closeReason: '本次岗位安排不适合',
  })
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(captainApplicationApi.reject).toHaveBeenCalledWith(
    '11',
    '51',
    { expectedVersion: 1, reason: '本次岗位安排不适合' },
    expect.any(String),
  )
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).toContain('申请已拒绝')
  w.unmount()
})
it('keeps the uncertain rejection body and operation key for network retry', async () => {
  vi.mocked(captainApplicationApi.reject).mockRejectedValueOnce(failure(0))
  const { w } = await setup('/account/teams/11/applications/51')
  await fillReject(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.get('textarea').element.value).toBe('本次岗位安排不适合')
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(vi.mocked(captainApplicationApi.reject).mock.calls[0]![3]).toBe(
    vi.mocked(captainApplicationApi.reject).mock.calls[1]![3],
  )
  w.unmount()
})
it('conflict preserves reason but requires rereading and renewed confirmation', async () => {
  vi.mocked(captainApplicationApi.reject).mockRejectedValue(failure(409))
  const { w } = await setup('/account/teams/11/applications/51')
  await fillReject(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.get('fieldset').attributes('disabled')).toBeDefined()
  await button(w, '重新读取本队申请').trigger('click')
  await flushPromises()
  expect(w.get('textarea').element.value).toBe('本次岗位安排不适合')
  expect(w.get('input').element.checked).toBe(false)
  w.unmount()
})
it.each([401, 403, 404])('write %i hides the previous private reason and form', async (status) => {
  vi.mocked(captainApplicationApi.reject).mockRejectedValue(failure(status))
  const { w } = await setup('/account/teams/11/applications/51')
  await fillReject(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.find('.captain-application-content').exists()).toBe(false)
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it('expired pending intent has no rejection form', async () => {
  vi.mocked(captainApplicationApi.detail).mockResolvedValue({
    ...detail,
    application: { ...detail.application, deadlinePassed: true },
  })
  const { w } = await setup('/account/teams/11/applications/51')
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it('dissolved team history has no rejection form', async () => {
  vi.mocked(teamApi.detail).mockResolvedValue({ lifecycle: 'DISSOLVED' } as Awaited<
    ReturnType<typeof teamApi.detail>
  >)
  const { w } = await setup('/account/teams/11/applications/51')
  expect(w.text()).toContain(detail.message)
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it('pending write blocks duplicate submits and ignores a receipt after logout', async () => {
  let resolve!: (value: { id: string; teamId: string; version: number; state: string }) => void
  vi.mocked(captainApplicationApi.reject).mockReturnValue(
    new Promise((ok) => {
      resolve = ok
    }),
  )
  const { w, session } = await setup('/account/teams/11/applications/51')
  await fillReject(w)
  await w.get('form').trigger('submit')
  await w.get('form').trigger('submit')
  expect(captainApplicationApi.reject).toHaveBeenCalledTimes(1)
  expect(w.get('fieldset').attributes('disabled')).toBeDefined()
  session.user = null
  await flushPromises()
  resolve({ id: '51', teamId: '11', version: 2, state: 'REJECTED' })
  await flushPromises()
  expect(w.text()).not.toContain('申请已拒绝')
  expect(w.text()).not.toContain(detail.message)
  w.unmount()
})
it('successful write with failed reread stays terminal and warns without another submit', async () => {
  const { w } = await setup('/account/teams/11/applications/51')
  await fillReject(w)
  vi.mocked(captainApplicationApi.detail).mockRejectedValue(failure(0))
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.text()).toContain('拒绝已保存，但最新记录未读取')
  expect(w.find('form').exists()).toBe(false)
  expect(captainApplicationApi.reject).toHaveBeenCalledTimes(1)
  w.unmount()
})
it('captain reads a rejected intent without changing it', async () => {
  vi.mocked(captainApplicationApi.detail).mockResolvedValue({
    ...detail,
    application: {
      ...detail.application,
      state: 'REJECTED',
      version: 2,
      closedAt: '2026-11-13T00:01:00Z',
    },
    closeReason: '岗位安排不适合（演示）',
  })
  const { w } = await setup('/account/teams/11/applications/51')
  expect(w.text()).toContain('已拒绝')
  expect(w.text()).toContain('拒绝记录')
  expect(w.text()).toContain('岗位安排不适合')
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
const button = (w: W, text: string) => w.findAll('button').find((b) => b.text() === text)!
const failure = (status: number) => new ApiError(status, { code: 'NOT_FOUND', message: '不可访问' })
it.each(['/account/teams/11/applications', '/account/teams/11/applications/51'])(
  'guest sees login and makes no private request: %s',
  async (path) => {
    const { w } = await setup(path, false)
    expect(w.text()).toContain('登录后继续')
    expect(captainApplicationApi.list).not.toHaveBeenCalled()
    expect(captainApplicationApi.detail).not.toHaveBeenCalled()
    w.unmount()
  },
)
it('list contains summaries, real detail links, pagination and no decision form', async () => {
  const { w } = await setup()
  expect(w.get('a[href="/account/teams/11/applications/51"]').text()).toContain('设计协作')
  expect(w.text()).not.toContain(detail.message)
  expect(w.find('.approval-form, .rejection-form').exists()).toBe(false)
  expect(captainApplicationApi.approve).not.toHaveBeenCalled()
  expect(captainApplicationApi.reject).not.toHaveBeenCalled()
  await button(w, '下一页').trigger('click')
  await flushPromises()
  expect(captainApplicationApi.list).toHaveBeenLastCalledWith('11', 2, 'ALL')
  expect(button(w, '下一页').attributes('disabled')).toBeDefined()
  w.unmount()
})
it('loads status and page from the URL and preserves the status when paginating', async () => {
  const { w, router } = await setup('/account/teams/11/applications?status=CLOSED')
  expect(captainApplicationApi.list).toHaveBeenLastCalledWith('11', 1, 'CLOSED')
  expect(w.get<HTMLSelectElement>('select').element.value).toBe('CLOSED')
  await button(w, '下一页').trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({ status: 'CLOSED', page: '2' })
  expect(captainApplicationApi.list).toHaveBeenLastCalledWith('11', 2, 'CLOSED')
  w.unmount()
})
it('keeps draft selection separate until apply, then resets page to one', async () => {
  const { w, router } = await setup('/account/teams/11/applications?status=CLOSED&page=2')
  await w.get('select').setValue('OVERDUE')
  expect(w.text()).toContain('已应用：已结案')
  expect(captainApplicationApi.list).toHaveBeenCalledTimes(1)
  await w.get('.captain-application-filters').trigger('submit')
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({ status: 'OVERDUE' })
  expect(captainApplicationApi.list).toHaveBeenLastCalledWith('11', 1, 'OVERDUE')
  expect(w.text()).toContain('已应用：截止已过、尚未结案')
  w.unmount()
})
it('refresh uses applied conditions and reset clears both URL and draft', async () => {
  const { w, router } = await setup('/account/teams/11/applications?status=PENDING&page=2')
  await w.get('select').setValue('CLOSED')
  await button(w, '刷新本队申请').trigger('click')
  await flushPromises()
  expect(captainApplicationApi.list).toHaveBeenLastCalledWith('11', 2, 'PENDING')
  await button(w, '重置条件').trigger('click')
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({})
  expect(w.get<HTMLSelectElement>('select').element.value).toBe('ALL')
  expect(captainApplicationApi.list).toHaveBeenLastCalledWith('11', 1, 'ALL')
  w.unmount()
})
it('browser back restores applied state and requests the old filter again', async () => {
  const { w, router } = await setup('/account/teams/11/applications?status=PENDING')
  await w.get('select').setValue('CLOSED')
  await w.get('.captain-application-filters').trigger('submit')
  await flushPromises()
  router.back()
  await flushPromises()
  expect(w.get<HTMLSelectElement>('select').element.value).toBe('PENDING')
  expect(captainApplicationApi.list).toHaveBeenLastCalledWith('11', 1, 'PENDING')
  w.unmount()
})
it('invalid URL performs no list request and can be repaired with reset', async () => {
  const { w } = await setup('/account/teams/11/applications?status=CLOSED&status=ALL')
  expect(captainApplicationApi.list).not.toHaveBeenCalled()
  expect(w.text()).toContain('请重置条件')
  await button(w, '重置条件').trigger('click')
  await flushPromises()
  expect(captainApplicationApi.list).toHaveBeenLastCalledWith('11', 1, 'ALL')
  w.unmount()
})
it('a filtered empty page explains no match instead of no account history', async () => {
  vi.mocked(captainApplicationApi.list).mockResolvedValue({
    items: [],
    page: 1,
    size: 20,
    total: 0,
  })
  const { w } = await setup('/account/teams/11/applications?status=OVERDUE')
  expect(w.text()).toContain('没有符合条件的申请')
  expect(w.text()).toContain('不会自动结案')
  expect(w.text()).not.toContain('本页暂无申请')
  w.unmount()
})
it('ignores old list results after changing the filter', async () => {
  let resolve!: (value: Awaited<ReturnType<typeof captainApplicationApi.list>>) => void
  vi.mocked(captainApplicationApi.list)
    .mockReturnValueOnce(
      new Promise((done) => {
        resolve = done
      }),
    )
    .mockResolvedValueOnce({
      items: [{ ...detail.application, id: '99' }],
      page: 1,
      size: 20,
      total: 1,
    })
  const { w, router } = await setup('/account/teams/11/applications')
  await router.push('/account/teams/11/applications?status=CLOSED')
  await flushPromises()
  resolve({ items: [detail.application], page: 1, size: 20, total: 1 })
  await flushPromises()
  expect(w.text()).toContain('申请 #99')
  expect(w.text()).not.toContain('申请 #51')
  w.unmount()
})
it('does not read filtered private histories for guests', async () => {
  const { w } = await setup('/account/teams/11/applications?status=OVERDUE', false)
  expect(captainApplicationApi.list).not.toHaveBeenCalled()
  expect(w.text()).toContain('登录后继续')
  expect(w.get('fieldset').attributes('disabled')).toBeDefined()
  w.unmount()
})
it('initial session restoration preserves a bookmarked filter and page', async () => {
  const { w, router, session } = await setup(
    '/account/teams/11/applications?status=CLOSED&page=2',
    false,
  )
  session.user = { id: '1', roles: ['USER'] } as NonNullable<typeof session.user>
  session.authGeneration++
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({ status: 'CLOSED', page: '2' })
  expect(w.get<HTMLSelectElement>('select').element.value).toBe('CLOSED')
  expect(captainApplicationApi.list).toHaveBeenLastCalledWith('11', 2, 'CLOSED')
  w.unmount()
})
it('a real identity change clears the prior applied filter and page', async () => {
  const { w, router, session } = await setup('/account/teams/11/applications?status=OVERDUE&page=2')
  session.user = { ...session.user!, id: '2' }
  session.authGeneration++
  await flushPromises()
  expect(router.currentRoute.value.query).toEqual({})
  expect(w.get<HTMLSelectElement>('select').element.value).toBe('ALL')
  expect(captainApplicationApi.list).toHaveBeenLastCalledWith('11', 1, 'ALL')
  w.unmount()
})
it('retries a failed filter using applied URL conditions rather than the unsubmitted selection', async () => {
  vi.mocked(captainApplicationApi.list).mockRejectedValueOnce(
    new ApiError(503, { code: 'UNAVAILABLE', message: '临时读取失败' }),
  )
  const { w } = await setup('/account/teams/11/applications?status=OVERDUE&page=2')
  expect(w.text()).toContain('临时读取失败')
  await w.get('select').setValue('CLOSED')
  await button(w, '重新加载').trigger('click')
  await flushPromises()
  expect(captainApplicationApi.list).toHaveBeenLastCalledWith('11', 2, 'OVERDUE')
  expect(w.text()).toContain('已应用：截止已过、尚未结案')
  w.unmount()
})
it('empty page does not fabricate people or requests', async () => {
  vi.mocked(captainApplicationApi.list).mockResolvedValue({
    items: [],
    page: 1,
    size: 20,
    total: 0,
  })
  const { w } = await setup()
  expect(w.text()).toContain('本页暂无申请')
  expect(w.find('ol').exists()).toBe(false)
  w.unmount()
})
it.each([401, 403, 404])('private list %i hides previously read data', async (status) => {
  const { w } = await setup()
  vi.mocked(captainApplicationApi.list).mockRejectedValue(failure(status))
  await button(w, '刷新本队申请').trigger('click')
  await flushPromises()
  expect(w.find('ol').exists()).toBe(false)
  expect(w.text()).not.toContain('设计协作')
  w.unmount()
})
it('network failure can retry a read', async () => {
  vi.mocked(captainApplicationApi.list).mockRejectedValueOnce(failure(0))
  const { w } = await setup()
  await button(w, '重新加载').trigger('click')
  await flushPromises()
  expect(w.text()).toContain('设计协作')
  w.unmount()
})
it('detail shows submitted text safely alongside explicit approval controls', async () => {
  vi.mocked(captainApplicationApi.detail).mockResolvedValue({
    ...detail,
    message: '<img src=x onerror=alert(1)>',
  })
  const { w } = await setup('/account/teams/11/applications/51')
  expect(w.text()).toContain('<img src=x onerror=alert(1)>')
  expect(w.find('.captain-application-content img').exists()).toBe(false)
  expect(w.find('form').exists()).toBe(true)
  expect(w.text()).toContain('批准申请并入队')
  w.unmount()
})
it('withdrawn details keep history and reason', async () => {
  vi.mocked(captainApplicationApi.detail).mockResolvedValue({
    recruitmentCurrent: false,
    application: {
      ...detail.application,
      state: 'WITHDRAWN',
      version: 2,
      closedAt: '2026-11-13T00:01:00Z',
    },
    message: detail.message,
    closeReason: '时间冲突（演示）',
  })
  const { w } = await setup('/account/teams/11/applications/51')
  expect(w.text()).toContain('撤回记录')
  expect(w.text()).toContain('时间冲突')
  w.unmount()
})
it('expired pending stays pending rather than claiming automatic closure', async () => {
  vi.mocked(captainApplicationApi.detail).mockResolvedValue({
    ...detail,
    application: { ...detail.application, deadlinePassed: true },
  })
  const { w } = await setup('/account/teams/11/applications/51')
  expect(w.text()).toContain('待处理意向')
  expect(w.text()).toContain('截止已过，尚未自动结案')
  w.unmount()
})
it('logout removes private detail immediately', async () => {
  const { w, session } = await setup('/account/teams/11/applications/51')
  session.user = null
  await flushPromises()
  expect(w.text()).not.toContain(detail.message)
  expect(w.text()).toContain('登录后继续')
  w.unmount()
})
it('new team resets pagination and stale route results cannot overwrite current data', async () => {
  let resolve!: (value: CaptainApplicationDetail) => void
  vi.mocked(captainApplicationApi.detail).mockReturnValueOnce(
    new Promise((ok) => {
      resolve = ok
    }),
  )
  const { w, router } = await setup('/account/teams/11/applications/51')
  await router.push('/account/teams/22/applications/52')
  await flushPromises()
  resolve({ ...detail, message: '旧路由私有理由' })
  await flushPromises()
  expect(captainApplicationApi.detail).toHaveBeenLastCalledWith('22', '52')
  expect(w.text()).not.toContain('旧路由私有理由')
  w.unmount()
})
it('switching teams on a list resets page to one', async () => {
  const { w, router } = await setup()
  await button(w, '下一页').trigger('click')
  await flushPromises()
  await router.push('/account/teams/22/applications')
  await flushPromises()
  expect(captainApplicationApi.list).toHaveBeenLastCalledWith('22', 1, 'ALL')
  w.unmount()
})
it('detail reread after permission loss removes the old reason', async () => {
  const { w } = await setup('/account/teams/11/applications/51')
  vi.mocked(captainApplicationApi.detail).mockRejectedValue(failure(404))
  await button(w, '重新读取本队申请').trigger('click')
  await flushPromises()
  expect(w.text()).not.toContain(detail.message)
  expect(w.find('.captain-application-content').exists()).toBe(false)
  w.unmount()
})
async function fillApproval(w: W) {
  const form = w.get('.approval-form')
  await form.get('textarea').setValue('已核对岗位与资格原文（演示）')
  for (const checkbox of form.findAll('input')) await checkbox.setValue(true)
}
it.each([false, undefined])(
  'hides approval for unavailable or unconfirmed original recruitment %s while preserving rejection',
  async (recruitmentCurrent) => {
    vi.mocked(captainApplicationApi.detail).mockResolvedValue({
      ...detail,
      recruitmentCurrent,
    } as CaptainApplicationDetail)
    const { w } = await setup('/account/teams/11/applications/51')
    expect(w.find('.approval-form').exists()).toBe(false)
    expect(w.find('.rejection-form').exists()).toBe(true)
    expect(w.text()).toContain(
      recruitmentCurrent === false
        ? '原申请对应的招募当前不可用于入队'
        : '尚未确认原申请版本是否仍可用',
    )
    await fillReject(w)
    await w.get('.rejection-form').trigger('submit')
    await flushPromises()
    expect(captainApplicationApi.reject).toHaveBeenCalledTimes(1)
    expect(captainApplicationApi.approve).not.toHaveBeenCalled()
    w.unmount()
  },
)
it('a reread with the same request version but an obsolete recruitment removes the old approval form', async () => {
  const { w } = await setup('/account/teams/11/applications/51')
  await fillApproval(w)
  vi.mocked(captainApplicationApi.detail).mockResolvedValue({
    ...detail,
    recruitmentCurrent: false,
  })
  await button(w, '重新读取本队申请').trigger('click')
  await flushPromises()
  expect(w.find('.approval-form').exists()).toBe(false)
  expect(w.find('.rejection-form').exists()).toBe(true)
  expect(captainApplicationApi.approve).not.toHaveBeenCalled()
  w.unmount()
})
it('availability recovery requires fresh approval confirmations instead of reusing old consent', async () => {
  const { w } = await setup('/account/teams/11/applications/51')
  await fillApproval(w)
  vi.mocked(captainApplicationApi.detail).mockResolvedValue({
    ...detail,
    recruitmentCurrent: false,
  })
  await button(w, '重新读取本队申请').trigger('click')
  await flushPromises()
  vi.mocked(captainApplicationApi.detail).mockResolvedValue(detail)
  await button(w, '重新读取本队申请').trigger('click')
  await flushPromises()
  expect(w.get<HTMLInputElement>('.approval-form input').element.checked).toBe(false)
  expect(button(w, '确认批准并入队').attributes('disabled')).toBeDefined()
  await w.get('.approval-form').trigger('submit')
  await flushPromises()
  expect(captainApplicationApi.approve).not.toHaveBeenCalled()
  w.unmount()
})
it('requires both qualification and explicit approval confirmations', async () => {
  const { w } = await setup('/account/teams/11/applications/51')
  expect(button(w, '确认批准并入队').attributes('disabled')).toBeDefined()
  await fillApproval(w)
  vi.mocked(captainApplicationApi.detail).mockResolvedValue({
    ...detail,
    application: { ...detail.application, state: 'ACCEPTED', version: 2 },
    closeReason: '已核对',
  })
  await w.get('.approval-form').trigger('submit')
  await flushPromises()
  expect(captainApplicationApi.approve).toHaveBeenCalledWith(
    '11',
    '51',
    { expectedVersion: 1, reason: '已核对岗位与资格原文（演示）', eligibilityAcknowledged: true },
    expect.any(String),
  )
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).toContain('站内入队已完成')
  w.unmount()
})
it('reuses approval key and body after uncertain failure', async () => {
  vi.mocked(captainApplicationApi.approve).mockRejectedValueOnce(failure(0))
  const { w } = await setup('/account/teams/11/applications/51')
  await fillApproval(w)
  await w.get('.approval-form').trigger('submit')
  await flushPromises()
  await w.get('.approval-form').trigger('submit')
  await flushPromises()
  expect(vi.mocked(captainApplicationApi.approve).mock.calls[0]).toEqual(
    vi.mocked(captainApplicationApi.approve).mock.calls[1],
  )
  w.unmount()
})
it('protects both decisions after an approval conflict until reread', async () => {
  vi.mocked(captainApplicationApi.approve).mockRejectedValueOnce(failure(409))
  const { w } = await setup('/account/teams/11/applications/51')
  await fillApproval(w)
  await w.get('.approval-form').trigger('submit')
  await flushPromises()
  expect(w.get('.approval-form fieldset').attributes('disabled')).toBeDefined()
  expect(w.get('.rejection-form fieldset').attributes('disabled')).toBeDefined()
  vi.mocked(captainApplicationApi.detail).mockRejectedValueOnce(failure(500))
  await button(w, '重新读取本队申请').trigger('click')
  await flushPromises()
  await button(w, '重新读取本队申请').trigger('click')
  await flushPromises()
  expect(w.get<HTMLInputElement>('.approval-form input').element.checked).toBe(false)
  expect(button(w, '确认批准并入队').attributes('disabled')).toBeDefined()
  w.unmount()
})
it.each([401, 403, 404])('approval status %s hides private detail', async (status) => {
  vi.mocked(captainApplicationApi.approve).mockRejectedValueOnce(failure(status))
  const { w } = await setup('/account/teams/11/applications/51')
  await fillApproval(w)
  await w.get('.approval-form').trigger('submit')
  await flushPromises()
  expect(w.find('.captain-application-content').exists()).toBe(false)
  w.unmount()
})
it('does not repeat a saved approval when reread fails', async () => {
  const { w } = await setup('/account/teams/11/applications/51')
  await fillApproval(w)
  vi.mocked(captainApplicationApi.detail).mockRejectedValueOnce(failure(500))
  await w.get('.approval-form').trigger('submit')
  await flushPromises()
  expect(w.text()).toContain('批准已保存，但最新记录未读取')
  expect(w.find('form').exists()).toBe(false)
  expect(captainApplicationApi.approve).toHaveBeenCalledTimes(1)
  w.unmount()
})
it('locks rejection while approval is in flight and ignores late result after route change', async () => {
  let finish!: () => void
  vi.mocked(captainApplicationApi.approve).mockImplementationOnce(
    () =>
      new Promise((resolve) => {
        finish = () => resolve({ id: '51', teamId: '11', state: 'ACCEPTED', version: 2 })
      }),
  )
  const { w, router } = await setup('/account/teams/11/applications/51')
  await fillApproval(w)
  await w.get('.approval-form').trigger('submit')
  expect(w.get('.rejection-form fieldset').attributes('disabled')).toBeDefined()
  await router.push('/account/teams/22/applications/52')
  await flushPromises()
  finish()
  await flushPromises()
  expect(w.text()).not.toContain('站内入队已完成')
  expect(w.get<HTMLTextAreaElement>('.approval-form textarea').element.value).toBe('')
  w.unmount()
})
