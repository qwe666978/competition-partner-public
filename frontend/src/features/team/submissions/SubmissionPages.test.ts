import { beforeEach, it, expect, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { mount, flushPromises } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { teamApi } from '../api'
import { submissionApi, type SubmissionSnapshot } from './api'
import { draft } from '../recruitment/testFixtures'
import { pending, snapshot } from './testFixtures'
import List from './SubmissionListPage.vue'
import Detail from './SubmissionDetailPage.vue'
vi.mock('../api', () => ({ teamApi: { detail: vi.fn() } }))
vi.mock('./api', async (original) => ({
  ...(await original<typeof import('./api')>()),
  submissionApi: { list: vi.fn(), detail: vi.fn(), submit: vi.fn(), withdraw: vi.fn() },
}))
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(teamApi.detail).mockResolvedValue(structuredClone(draft.team))
  vi.mocked(submissionApi.list).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  vi.mocked(submissionApi.detail).mockResolvedValue(structuredClone(snapshot))
  vi.mocked(submissionApi.submit).mockResolvedValue({
    id: '71',
    teamId: '11',
    teamVersion: 2,
    state: 'PENDING',
  })
  vi.mocked(submissionApi.withdraw).mockResolvedValue({
    id: '71',
    teamId: '11',
    teamVersion: 3,
    state: 'WITHDRAWN',
  })
})
it('approved history stays private and does not offer a second submission or withdrawal', async () => {
  vi.mocked(submissionApi.detail).mockResolvedValue({
    ...snapshot,
    state: 'APPROVED',
    closedAt: '2026-11-12T00:00:00Z',
    closeReason: '测试审核记录，不是主办方确认',
  })
  const { w } = await setup(true)
  expect(w.text()).toContain('审核通过')
  expect(w.text()).toContain('当前可见性以实时条件为准')
  expect(w.text()).toContain('测试审核记录，不是主办方确认')
  expect(w.find('form').exists()).toBe(false)
  expect(submissionApi.submit).not.toHaveBeenCalled()
  expect(submissionApi.withdraw).not.toHaveBeenCalled()
  w.unmount()
})
it('rejected history displays the saved reason as plain text', async () => {
  vi.mocked(submissionApi.detail).mockResolvedValue({
    ...snapshot,
    state: 'REJECTED',
    closedAt: '2026-11-12T00:00:00Z',
    closeReason: '<img src=x>补充说明',
  })
  const { w } = await setup(true)
  expect(w.text()).toContain('已驳回')
  expect(w.text()).toContain('<img src=x>补充说明')
  expect(w.find('img').exists()).toBe(false)
  w.unmount()
})
async function setup(detail = false, signedIn = true) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (signedIn)
    session.user = {
      id: '1',
      email: 'ui@example.test',
      nickname: '测试',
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
      { path: '/teams/:id/submissions', component: List },
      { path: '/teams/:id/submissions/:submissionId', component: Detail },
      { path: '/:pathMatch(.*)*', component: { template: '<p>其他页面</p>' } },
    ],
  })
  await router.push(`/teams/11/submissions${detail ? '/71' : ''}`)
  await router.isReady()
  const wrapper = mount(detail ? Detail : List, { global: { plugins: [pinia, router] } })
  await flushPromises()
  return { w: wrapper, session, router }
}
async function confirmSubmit(w: Awaited<ReturnType<typeof setup>>['w']) {
  await w.get('input[type=checkbox]').setValue(true)
  await w.get('form').trigger('submit')
  await flushPromises()
}
function pendingTeam() {
  vi.mocked(teamApi.detail).mockResolvedValue({
    ...draft.team,
    reviewStatus: 'PENDING',
    version: 2,
  })
  vi.mocked(submissionApi.list).mockResolvedValue({ items: [pending], page: 1, size: 20, total: 1 })
}
it('guests cannot request either private list or snapshot', async () => {
  for (const detail of [false, true]) {
    const { w } = await setup(detail, false)
    expect(w.text()).toContain('登录后继续')
    w.unmount()
  }
  expect(teamApi.detail).not.toHaveBeenCalled()
  expect(submissionApi.list).not.toHaveBeenCalled()
  expect(submissionApi.detail).not.toHaveBeenCalled()
})
it('empty history teaches saving first and submit requires fresh acknowledgment', async () => {
  const { w } = await setup()
  expect(w.text()).toContain('尚无本页记录')
  expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', false)
  await w.get('form').trigger('submit')
  expect(submissionApi.submit).not.toHaveBeenCalled()
  await confirmSubmit(w)
  expect(submissionApi.submit).toHaveBeenCalledWith(
    '11',
    { expectedVersion: 1, eligibilityAcknowledged: true },
    expect.any(String),
  )
  expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', false)
  expect(w.text()).toContain('招募已提交待处理，仍未公开')
  expect(w.find('.el-alert--success').exists()).toBe(true)
  w.unmount()
})
it('uncertain submission retries its original key', async () => {
  vi.mocked(submissionApi.submit).mockRejectedValueOnce(new Error('offline'))
  const { w } = await setup()
  await confirmSubmit(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(vi.mocked(submissionApi.submit).mock.calls[1]![2]).toBe(
    vi.mocked(submissionApi.submit).mock.calls[0]![2],
  )
  w.unmount()
})
it('409 prevents resubmission until explicit reread and new acknowledgment', async () => {
  vi.mocked(submissionApi.submit).mockRejectedValue(
    new ApiError(409, { code: 'CONFLICT', message: '版本冲突' }),
  )
  const { w } = await setup()
  await confirmSubmit(w)
  await w.get('form').trigger('submit')
  expect(submissionApi.submit).toHaveBeenCalledTimes(1)
  expect(w.text()).toContain('重新读取提交记录后重新确认')
  expect(w.find('.el-alert--error').exists()).toBe(true)
  await w
    .findAll('button')
    .find((b) => b.text() === '重新读取提交记录')!
    .trigger('click')
  await flushPromises()
  expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', false)
  await w.get('form').trigger('submit')
  expect(submissionApi.submit).toHaveBeenCalledTimes(1)
  w.unmount()
})
it('successful write followed by read failure never becomes a repeatable write', async () => {
  const { w } = await setup()
  vi.mocked(submissionApi.list).mockRejectedValue(new Error('offline'))
  await confirmSubmit(w)
  expect(w.text()).toContain('操作已保存，但最新记录未读取')
  expect(w.find('.el-alert--warning').exists()).toBe(true)
  expect(w.find('form').exists()).toBe(false)
  expect(submissionApi.submit).toHaveBeenCalledTimes(1)
  w.unmount()
})
it('pending projection blocks a second submit even when this history page has no pending item', async () => {
  vi.mocked(teamApi.detail).mockResolvedValue({ ...draft.team, reviewStatus: 'PENDING' })
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).toContain('存在待处理招募')
  expect(submissionApi.submit).not.toHaveBeenCalled()
  w.unmount()
})
it('withdrawal requires reason and independent confirmation, and uses current team version', async () => {
  pendingTeam()
  const { w } = await setup()
  await w.get('form').trigger('submit')
  await w.get('#withdraw-reason').setValue('  补充资料  ')
  await w.get('form').trigger('submit')
  expect(submissionApi.withdraw).not.toHaveBeenCalled()
  await confirmSubmit(w)
  expect(submissionApi.withdraw).toHaveBeenCalledWith(
    '11',
    '71',
    { expectedVersion: 2, reason: '补充资料' },
    expect.any(String),
  )
  expect(w.get('#withdraw-reason').element).toHaveProperty('value', '')
  expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', false)
  w.unmount()
})
it('overlong withdrawal reason cannot bypass submit handler', async () => {
  pendingTeam()
  const { w } = await setup()
  await w.get('#withdraw-reason').setValue('长'.repeat(801))
  await confirmSubmit(w)
  expect(submissionApi.withdraw).not.toHaveBeenCalled()
  w.unmount()
})
it('uncertain withdrawal keeps the reason and key for retry', async () => {
  pendingTeam()
  vi.mocked(submissionApi.withdraw).mockRejectedValueOnce(new Error('offline'))
  const { w } = await setup()
  await w.get('#withdraw-reason').setValue('重新核对')
  await confirmSubmit(w)
  expect(w.get('#withdraw-reason').element).toHaveProperty('value', '重新核对')
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(vi.mocked(submissionApi.withdraw).mock.calls[1]![3]).toBe(
    vi.mocked(submissionApi.withdraw).mock.calls[0]![3],
  )
  w.unmount()
})
it('dissolved or invalid member counts expose history without write controls', async () => {
  for (const patch of [
    { lifecycle: 'DISSOLVED' },
    { memberCount: 0 },
    { memberCount: 4 },
    { version: Number.MAX_SAFE_INTEGER + 1 },
  ]) {
    vi.mocked(teamApi.detail).mockResolvedValue({ ...draft.team, ...patch })
    const { w } = await setup()
    expect(w.find('form').exists()).toBe(false)
    w.unmount()
  }
})
it('current captain of a multi-member team can resubmit unchanged saved recruitment', async () => {
  vi.mocked(teamApi.detail).mockResolvedValue({ ...draft.team, memberCount: 2, version: 9 })
  const { w } = await setup()
  await confirmSubmit(w)
  expect(submissionApi.submit).toHaveBeenCalledWith(
    '11',
    { expectedVersion: 9, eligibilityAcknowledged: true },
    expect.any(String),
  )
  expect(w.text()).toContain('招募已提交待处理，仍未公开')
  w.unmount()
})
it('pagination loads only the requested page and resets confirmation', async () => {
  vi.mocked(submissionApi.list).mockResolvedValue({
    items: [pending],
    page: 1,
    size: 20,
    total: 21,
  })
  const { w } = await setup()
  await w.get('input[type=checkbox]').setValue(true)
  await w
    .findAll('button')
    .find((b) => b.text() === '下一页')!
    .trigger('click')
  await flushPromises()
  expect(submissionApi.list).toHaveBeenLastCalledWith('11', 2)
  expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', false)
  w.unmount()
})
it('late write success cannot display after a different identity logs in', async () => {
  let resolve!: (v: Awaited<ReturnType<typeof submissionApi.submit>>) => void
  vi.mocked(submissionApi.submit).mockReturnValue(
    new Promise((done) => {
      resolve = done
    }),
  )
  const { w, session } = await setup()
  await confirmSubmit(w)
  session.user = { ...session.user!, id: '2' }
  await flushPromises()
  resolve({ id: '71', teamId: '11', teamVersion: 2, state: 'PENDING' })
  await flushPromises()
  expect(w.text()).not.toContain('招募已提交待处理，仍未公开')
  w.unmount()
})
it('switching team while a write waits discards its receipt', async () => {
  let resolve!: (v: Awaited<ReturnType<typeof submissionApi.submit>>) => void
  vi.mocked(submissionApi.submit).mockReturnValue(
    new Promise((done) => {
      resolve = done
    }),
  )
  const { w, router } = await setup()
  await confirmSubmit(w)
  await router.push('/teams/12/submissions')
  await flushPromises()
  resolve({ id: '71', teamId: '11', teamVersion: 2, state: 'PENDING' })
  await flushPromises()
  expect(w.text()).not.toContain('招募已提交待处理，仍未公开')
  expect(submissionApi.list).toHaveBeenLastCalledWith('12', 1)
  w.unmount()
})
it('snapshot renders stored names and plain text without fetching mutable drafts or dictionary', async () => {
  const { w } = await setup(true)
  expect(w.text()).toContain('历史团队')
  expect(w.text()).toContain('历史技能名（艺术设计）')
  expect(w.text()).toContain('<img src=x onerror=alert(1)>历史目标')
  expect(w.find('img').exists()).toBe(false)
  expect(w.find('form').exists()).toBe(false)
  expect(teamApi.detail).not.toHaveBeenCalled()
  w.unmount()
})
it('404 or 403 snapshot errors do not reveal previous private content', async () => {
  for (const status of [404, 403]) {
    vi.mocked(submissionApi.detail).mockRejectedValue(
      new ApiError(status, { code: 'DENIED', message: '不可访问' }),
    )
    const { w } = await setup(true)
    expect(w.text()).not.toContain('历史团队')
    expect(w.find('.snapshot-position').exists()).toBe(false)
    w.unmount()
  }
})
it('snapshot follows its route and rejects a late response for a different snapshot', async () => {
  let resolve!: (v: SubmissionSnapshot) => void
  vi.mocked(submissionApi.detail).mockReturnValueOnce(
    new Promise((done) => {
      resolve = done
    }),
  )
  const { w, router } = await setup(true)
  vi.mocked(submissionApi.detail).mockResolvedValue({ ...snapshot, id: '72', name: '新快照' })
  await router.push('/teams/11/submissions/72')
  await flushPromises()
  resolve(snapshot)
  await flushPromises()
  expect(w.text()).toContain('新快照')
  expect(w.text()).not.toContain('历史团队')
  w.unmount()
})
it('session expiry hides controls and offers login', async () => {
  vi.mocked(teamApi.detail).mockRejectedValue(
    new ApiError(401, { code: 'AUTHENTICATION_REQUIRED', message: '重新登录' }),
  )
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).toContain('重新登录')
  w.unmount()
})
