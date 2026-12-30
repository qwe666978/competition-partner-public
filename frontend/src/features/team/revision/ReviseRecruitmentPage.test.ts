import { beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { mount, flushPromises } from '@vue/test-utils'
import type { Component } from 'vue'
import { useSessionStore } from '../../../stores/session'
import type { UserProfile } from '../../auth/types'
import { ApiError } from '../../../api/http'
import { teamApi, type Team } from '../api'
import { draft } from '../recruitment/testFixtures'
import Page from './ReviseRecruitmentPage.vue'
import Detail from '../TeamDetailPage.vue'
vi.mock('../api', () => ({
  teamApi: { detail: vi.fn(), reviseRecruitment: vi.fn(), dissolve: vi.fn() },
}))
const user: UserProfile = {
  id: '1',
  email: 'revision-ui@example.test',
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
const team: Team = { ...draft.team, name: '合成已审团队', reviewStatus: 'APPROVED', version: 4 }
const working: Team = { ...team, reviewStatus: 'DRAFT', version: 5 }
const result = { teamId: '11', version: 5, baseSubmissionId: '71' }
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(teamApi.detail).mockResolvedValue({ ...team })
  vi.mocked(teamApi.reviseRecruitment).mockResolvedValue(result)
})
async function setup(component: Component = Page, signedIn = true) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (signedIn) session.user = { ...user }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/test/:id', component },
      { path: '/:pathMatch(.*)*', component: { template: '<p>其他页面</p>' } },
    ],
  })
  await router.push('/test/11')
  await router.isReady()
  const w = mount(component, { global: { plugins: [pinia, router] } })
  await flushPromises()
  return { w, session, router }
}
type Wrapper = Awaited<ReturnType<typeof setup>>['w']
const consent = (w: Wrapper) => w.get('[type=checkbox]').setValue(true)
async function submit(w: Wrapper) {
  await w.get('form').trigger('submit')
  await flushPromises()
}
async function refresh(w: Wrapper) {
  await w
    .findAll('button')
    .find((b) => b.text() === '读取最新修订状态')!
    .trigger('click')
  await flushPromises()
}
function pending<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((done) => {
    resolve = done
  })
  return { promise, resolve }
}
const fail = (status: number) => new ApiError(status, { code: 'TEST', message: '不能继续' })

it('does not read private teams for guests', async () => {
  const { w } = await setup(Page, false)
  expect(w.text()).toContain('登录后继续')
  expect(teamApi.detail).not.toHaveBeenCalled()
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it('requires explicit consent and posts only the current version, then offers separate editing and submission', async () => {
  const { w } = await setup()
  expect(w.text()).toContain('提交复审后，旧招募暂停公开和新入队')
  expect(w.text()).toContain('撤回或驳回不恢复旧版')
  expect(w.text()).toContain('已关闭招募不会自动重开')
  await submit(w)
  expect(teamApi.reviseRecruitment).not.toHaveBeenCalled()
  await consent(w)
  vi.mocked(teamApi.detail).mockResolvedValue(working)
  await submit(w)
  expect(teamApi.reviseRecruitment).toHaveBeenCalledWith(
    '11',
    { expectedVersion: 4 },
    expect.any(String),
  )
  expect(w.find('form').exists()).toBe(false)
  expect(w.find('.el-alert--success').exists()).toBe(true)
  expect(w.get('a[href="/account/teams/11/recruitment"]').text()).toBe('编辑私有工作稿')
  expect(w.get('a[href="/account/teams/11/submissions"]').text()).toBe('查看与提交复审')
  w.unmount()
})
it('permits private revision of closed approved recruitment without reopening it', async () => {
  vi.mocked(teamApi.detail).mockResolvedValue({ ...team, recruitmentStatus: 'CLOSED' })
  const { w } = await setup()
  await consent(w)
  await submit(w)
  expect(teamApi.reviseRecruitment).toHaveBeenCalledTimes(1)
  w.unmount()
})
it.each([
  { reviewStatus: 'PENDING' },
  { reviewStatus: 'DRAFT' },
  { reviewStatus: 'UNKNOWN' },
  { lifecycle: 'COMPLETED' },
  { lifecycle: 'DISSOLVED' },
  { recruitmentStatus: 'UNKNOWN' },
  { memberCount: 0 },
  { memberCount: 1.5 },
  { memberCount: -1 },
  { version: 0 },
  { version: 1.5 },
])('fails closed for unavailable context %j', async (change) => {
  vi.mocked(teamApi.detail).mockResolvedValue({ ...team, ...change })
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(false)
  expect(teamApi.reviseRecruitment).not.toHaveBeenCalled()
  w.unmount()
})
it('allows continuing an existing draft without pretending it was opened again', async () => {
  vi.mocked(teamApi.detail).mockResolvedValue(working)
  const { w } = await setup()
  expect(w.text()).toContain('已有私有工作稿')
  expect(w.find('.el-alert--success').exists()).toBe(false)
  expect(w.find('a[href="/account/teams/11/recruitment"]').exists()).toBe(true)
  w.unmount()
})
it('continues a multiple-member working draft with a separate editing link and occupancy warning', async () => {
  vi.mocked(teamApi.detail).mockResolvedValue({ ...working, memberCount: 2 })
  const { w } = await setup()
  expect(w.text()).toContain('总容量和各岗位目标不能低于实际占用')
  expect(w.find('a[href="/account/teams/11/recruitment"]').exists()).toBe(true)
  w.unmount()
})
it.each([401, 403, 404])('hides private content on read %i', async (status) => {
  vi.mocked(teamApi.detail).mockRejectedValue(fail(status))
  const { w } = await setup()
  expect(w.text()).not.toContain(team.name)
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it.each([401, 403, 404])('hides old content after write %i', async (status) => {
  vi.mocked(teamApi.reviseRecruitment).mockRejectedValue(fail(status))
  const { w } = await setup()
  await consent(w)
  await submit(w)
  expect(w.text()).not.toContain(team.name)
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it('does not expose actionable content while reading', async () => {
  const d = pending<Team>()
  vi.mocked(teamApi.detail).mockReturnValueOnce(d.promise)
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(false)
  expect(w.find('[aria-label="正在读取资料"]').exists()).toBe(true)
  d.resolve(team)
  await flushPromises()
  expect(w.find('form').exists()).toBe(true)
  w.unmount()
})
it('prevents duplicate writes and manual refresh during a write', async () => {
  const d = pending<typeof result>()
  vi.mocked(teamApi.reviseRecruitment).mockReturnValue(d.promise)
  const { w } = await setup()
  await consent(w)
  await submit(w)
  await submit(w)
  await refresh(w)
  expect(teamApi.reviseRecruitment).toHaveBeenCalledTimes(1)
  expect(teamApi.detail).toHaveBeenCalledTimes(1)
  d.resolve(result)
  await flushPromises()
  w.unmount()
})
it('retries unknown outcomes with the same request and key', async () => {
  vi.mocked(teamApi.reviseRecruitment).mockRejectedValueOnce(new Error('网络未知'))
  const { w } = await setup()
  await consent(w)
  await submit(w)
  const original = vi.mocked(teamApi.reviseRecruitment).mock.calls[0]
  await submit(w)
  expect(vi.mocked(teamApi.reviseRecruitment).mock.calls[1]).toEqual(original)
  w.unmount()
})
it('requires a successful reread and renewed consent after conflict', async () => {
  vi.mocked(teamApi.reviseRecruitment).mockRejectedValueOnce(fail(409))
  const { w } = await setup()
  await consent(w)
  await submit(w)
  await submit(w)
  expect(teamApi.reviseRecruitment).toHaveBeenCalledTimes(1)
  vi.mocked(teamApi.detail).mockRejectedValueOnce(new Error('读取失败'))
  await refresh(w)
  expect(w.find('form').exists()).toBe(false)
  vi.mocked(teamApi.detail).mockResolvedValue({ ...team, version: 8 })
  await refresh(w)
  expect(w.get('[type=checkbox]').element).toHaveProperty('checked', false)
  await submit(w)
  expect(teamApi.reviseRecruitment).toHaveBeenCalledTimes(1)
  await consent(w)
  await submit(w)
  const calls = vi.mocked(teamApi.reviseRecruitment).mock.calls
  expect(calls[1]![1]).toEqual({ expectedVersion: 8 })
  expect(calls[1]![2]).not.toBe(calls[0]![2])
  w.unmount()
})
it('locks known saved writes across read failure and recovers with a later reread', async () => {
  const { w } = await setup()
  await consent(w)
  vi.mocked(teamApi.detail).mockRejectedValueOnce(new Error('读取失败'))
  await submit(w)
  expect(w.text()).toContain('开启修订已保存')
  expect(w.find('form').exists()).toBe(false)
  vi.mocked(teamApi.detail).mockResolvedValue(working)
  await refresh(w)
  expect(w.find('.el-alert--success').exists()).toBe(true)
  expect(teamApi.reviseRecruitment).toHaveBeenCalledTimes(1)
  w.unmount()
})
it('does not allow resubmission when a known saved write rereads an unexpected approved state', async () => {
  const { w } = await setup()
  await consent(w)
  await submit(w)
  await refresh(w)
  expect(w.find('form').exists()).toBe(false)
  expect(w.find('.el-alert--warning').exists()).toBe(true)
  expect(teamApi.reviseRecruitment).toHaveBeenCalledTimes(1)
  w.unmount()
})
it.each(['identity', 'authentication', 'route'])(
  'isolates late responses after changing %s',
  async (change) => {
    const d = pending<typeof result>()
    vi.mocked(teamApi.reviseRecruitment).mockReturnValue(d.promise)
    const { w, session, router } = await setup()
    await consent(w)
    await submit(w)
    if (change === 'identity') session.user = { ...user, id: '2' }
    else if (change === 'authentication') session.authGeneration++
    else await router.push('/test/12')
    await flushPromises()
    d.resolve(result)
    await flushPromises()
    expect(w.text()).not.toContain('私有招募修订已开启。')
    expect(w.get('[type=checkbox]').element).toHaveProperty('checked', false)
    w.unmount()
  },
)
it('renders untrusted names as text', async () => {
  vi.mocked(teamApi.detail).mockResolvedValue({ ...team, name: '<img src=x onerror=alert(1)>' })
  const { w } = await setup()
  expect(w.text()).toContain('<img src=x onerror=alert(1)>')
  expect(w.find('img').exists()).toBe(false)
  w.unmount()
})
it.each([
  [{}, true],
  [{ recruitmentStatus: 'CLOSED' }, true],
  [{ memberCount: 2 }, true],
  [{ memberCount: 0 }, false],
  [{ memberCount: 1.5 }, false],
  [{ reviewStatus: 'PENDING' }, false],
  [{ reviewStatus: 'DRAFT' }, false],
  [{ lifecycle: 'COMPLETED' }, false],
] as [Partial<Team>, boolean][])(
  'detail shows the revision entry only in eligible context %j',
  async (change, shown) => {
    vi.mocked(teamApi.detail).mockResolvedValue({ ...team, ...change })
    const { w } = await setup(Detail)
    expect(w.find('a[href="/account/teams/11/recruitment/revise"]').exists()).toBe(shown)
    w.unmount()
  },
)

it('opens a multiple-member revision only after confirmation and preserves the current version', async () => {
  vi.mocked(teamApi.detail).mockResolvedValue({ ...team, memberCount: 3, version: 9 })
  const { w } = await setup()
  await submit(w)
  expect(teamApi.reviseRecruitment).not.toHaveBeenCalled()
  await consent(w)
  vi.mocked(teamApi.detail).mockResolvedValue({ ...working, memberCount: 3, version: 10 })
  await submit(w)
  expect(teamApi.reviseRecruitment).toHaveBeenCalledWith(
    '11',
    { expectedVersion: 9 },
    expect.any(String),
  )
  expect(w.get('a[href="/account/teams/11/recruitment"]').text()).toBe('编辑私有工作稿')
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
