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
import Page from './CloseRecruitmentPage.vue'
import Detail from '../TeamDetailPage.vue'
vi.mock('../api', () => ({
  teamApi: { detail: vi.fn(), closeRecruitment: vi.fn(), dissolve: vi.fn() },
}))
const user: UserProfile = {
  id: '1',
  email: 'closure-ui@example.test',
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
const team: Team = { ...draft.team, name: '合成关闭招募团队', memberCount: 2, version: 4 }
const closed: Team = { ...team, recruitmentStatus: 'CLOSED', version: 5 }
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(teamApi.detail).mockResolvedValue({ ...team })
  vi.mocked(teamApi.closeRecruitment).mockResolvedValue({
    id: '11',
    version: 5,
    recruitmentStatus: 'CLOSED',
  })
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
async function fill(w: Wrapper, reason = '保留现有成员，停止招募') {
  await w.get('textarea').setValue(reason)
  await w.get('[type=checkbox]').setValue(true)
}
async function refresh(w: Wrapper) {
  await w
    .findAll('button')
    .find((b) => b.text() === '读取最新招募状态')!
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

it('does not read private team data for guests', async () => {
  const { w } = await setup(Page, false)
  expect(w.text()).toContain('登录后继续')
  expect(w.find('form').exists()).toBe(false)
  expect(teamApi.detail).not.toHaveBeenCalled()
  w.unmount()
})
it('requires reason and explicit consent and submits only the current version', async () => {
  const { w } = await setup()
  expect(w.text()).toContain('当前有效成员 2 人')
  expect(w.text()).toContain('暂不支持重新开放招募')
  expect(w.text()).toContain('这不代表官方退赛')
  expect(w.get('[type=checkbox]').element).toHaveProperty('checked', false)
  await w.get('form').trigger('submit')
  expect(teamApi.closeRecruitment).not.toHaveBeenCalled()
  await w.get('textarea').setValue('原因')
  await w.get('form').trigger('submit')
  expect(teamApi.closeRecruitment).not.toHaveBeenCalled()
  await fill(w)
  vi.mocked(teamApi.detail).mockResolvedValue(closed)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(teamApi.closeRecruitment).toHaveBeenCalledWith(
    '11',
    { expectedVersion: 4, reason: '保留现有成员，停止招募' },
    expect.any(String),
  )
  expect(w.text()).toContain('招募已关闭')
  expect(w.text()).toContain('当前有效成员 2 人')
  expect(w.find('form').exists()).toBe(false)
  expect(w.find('.el-alert--success').exists()).toBe(true)
  w.unmount()
})
it('editing a reason clears consent and rejects empty or oversized input', async () => {
  const { w } = await setup()
  await fill(w)
  await w.get('textarea').setValue('改动原因')
  expect(w.get('[type=checkbox]').element).toHaveProperty('checked', false)
  await w.get('form').trigger('submit')
  expect(teamApi.closeRecruitment).not.toHaveBeenCalled()
  for (const reason of ['   ', '长'.repeat(801)]) {
    await fill(w, reason)
    await w.get('form').trigger('submit')
    expect(teamApi.closeRecruitment).not.toHaveBeenCalled()
  }
  w.unmount()
})
it('a successful reread binds confirmation to updated count and version', async () => {
  const { w } = await setup()
  await fill(w)
  vi.mocked(teamApi.detail).mockResolvedValue({ ...team, memberCount: 3, version: 8 })
  await refresh(w)
  expect(w.text()).toContain('当前有效成员 3 人')
  expect(w.get('[type=checkbox]').element).toHaveProperty('checked', false)
  await w.get('form').trigger('submit')
  expect(teamApi.closeRecruitment).not.toHaveBeenCalled()
  await fill(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(teamApi.closeRecruitment).toHaveBeenCalledWith(
    '11',
    { expectedVersion: 8, reason: '保留现有成员，停止招募' },
    expect.any(String),
  )
  w.unmount()
})
it.each([
  { recruitmentStatus: 'CLOSED' },
  { lifecycle: 'DISSOLVED' },
  { recruitmentStatus: 'UNKNOWN' },
  { memberCount: 0 },
])('fails closed for unavailable context %j', async (change) => {
  vi.mocked(teamApi.detail).mockResolvedValue({ ...team, ...change })
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(false)
  expect(teamApi.closeRecruitment).not.toHaveBeenCalled()
  w.unmount()
})
it.each([401, 403, 404])('hides private content on read %i', async (status) => {
  vi.mocked(teamApi.detail).mockRejectedValue(fail(status))
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain(team.name)
  expect(teamApi.closeRecruitment).not.toHaveBeenCalled()
  w.unmount()
})
it.each([401, 403, 404])('hides old private content after write %i', async (status) => {
  vi.mocked(teamApi.closeRecruitment).mockRejectedValue(fail(status))
  const { w } = await setup()
  await fill(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain(team.name)
  w.unmount()
})
it('shows loading without stale actionable content', async () => {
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
it('prevents duplicate saves and rereads during a write', async () => {
  const d = pending<{ id: string; version: number; recruitmentStatus: string }>()
  vi.mocked(teamApi.closeRecruitment).mockReturnValue(d.promise)
  const { w } = await setup()
  await fill(w)
  await w.get('form').trigger('submit')
  await w.get('form').trigger('submit')
  await refresh(w)
  expect(teamApi.closeRecruitment).toHaveBeenCalledTimes(1)
  expect(teamApi.detail).toHaveBeenCalledTimes(1)
  d.resolve({ id: '11', version: 5, recruitmentStatus: 'CLOSED' })
  await flushPromises()
  w.unmount()
})
it('retries unknown outcomes using the same body and key', async () => {
  vi.mocked(teamApi.closeRecruitment).mockRejectedValueOnce(new Error('网络未知'))
  const { w } = await setup()
  await fill(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  const original = vi.mocked(teamApi.closeRecruitment).mock.calls[0]
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(vi.mocked(teamApi.closeRecruitment).mock.calls[1]).toEqual(original)
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it('requires fresh consent and a different key for changed input', async () => {
  vi.mocked(teamApi.closeRecruitment).mockRejectedValueOnce(new Error('未知结果'))
  const { w } = await setup()
  await fill(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  const key = vi.mocked(teamApi.closeRecruitment).mock.calls[0]![2]
  await w.get('textarea').setValue('补充原因')
  await w.get('form').trigger('submit')
  expect(teamApi.closeRecruitment).toHaveBeenCalledTimes(1)
  await w.get('[type=checkbox]').setValue(true)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(vi.mocked(teamApi.closeRecruitment).mock.calls[1]![2]).not.toBe(key)
  w.unmount()
})
it('409 stays blocked until a successful manual reread and renewed consent', async () => {
  vi.mocked(teamApi.closeRecruitment).mockRejectedValueOnce(fail(409))
  const { w } = await setup()
  await fill(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  await w.get('form').trigger('submit')
  expect(teamApi.closeRecruitment).toHaveBeenCalledTimes(1)
  vi.mocked(teamApi.detail).mockRejectedValueOnce(new Error('读取失败'))
  await refresh(w)
  expect(w.find('form').exists()).toBe(false)
  await refresh(w)
  expect(w.get('[type=checkbox]').element).toHaveProperty('checked', false)
  await w.get('form').trigger('submit')
  expect(teamApi.closeRecruitment).toHaveBeenCalledTimes(1)
  w.unmount()
})
it('a saved close followed by read failure cannot submit again, and later recovery is success', async () => {
  const { w } = await setup()
  await fill(w)
  vi.mocked(teamApi.detail).mockRejectedValueOnce(new Error('读取失败'))
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.text()).toContain('关闭招募已保存')
  expect(w.find('form').exists()).toBe(false)
  vi.mocked(teamApi.detail).mockResolvedValue(closed)
  await refresh(w)
  expect(w.find('.el-alert--success').exists()).toBe(true)
  expect(w.find('form').exists()).toBe(false)
  expect(teamApi.closeRecruitment).toHaveBeenCalledTimes(1)
  w.unmount()
})
it('known saved writes remain locked even when reread unexpectedly returns OPEN', async () => {
  const { w } = await setup()
  await fill(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  await refresh(w)
  expect(w.find('form').exists()).toBe(false)
  expect(w.find('.el-alert--warning').exists()).toBe(true)
  expect(teamApi.closeRecruitment).toHaveBeenCalledTimes(1)
  w.unmount()
})
it.each(['identity', 'authentication', 'route'])(
  'isolates late write responses after changing %s',
  async (change) => {
    const d = pending<{ id: string; version: number; recruitmentStatus: string }>()
    vi.mocked(teamApi.closeRecruitment).mockReturnValue(d.promise)
    const { w, session, router } = await setup()
    await fill(w)
    await w.get('form').trigger('submit')
    if (change === 'identity') session.user = { ...user, id: '2' }
    else if (change === 'authentication') session.authGeneration++
    else await router.push('/test/12')
    await flushPromises()
    d.resolve({ id: '11', version: 5, recruitmentStatus: 'CLOSED' })
    await flushPromises()
    expect(w.text()).not.toContain('关闭招募已保存')
    expect(w.get('textarea').element).toHaveProperty('value', '')
    expect(w.get('[type=checkbox]').element).toHaveProperty('checked', false)
    w.unmount()
  },
)
it('renders names as text, not HTML', async () => {
  vi.mocked(teamApi.detail).mockResolvedValue({ ...team, name: '<img src=x onerror=alert(1)>' })
  const { w } = await setup()
  expect(w.text()).toContain('<img src=x onerror=alert(1)>')
  expect(w.find('img').exists()).toBe(false)
  w.unmount()
})
it.each(['OPEN', 'CLOSED', 'UNKNOWN'])(
  'team detail exposes only compatible actions for %s',
  async (recruitmentStatus) => {
    vi.mocked(teamApi.detail).mockResolvedValue({ ...team, recruitmentStatus })
    const { w } = await setup(Detail)
    expect(w.find('a[href="/account/teams/11/close-recruitment"]').exists()).toBe(
      recruitmentStatus === 'OPEN',
    )
    expect(w.find('a[href="/account/teams/11/invitations/new"]').exists()).toBe(
      recruitmentStatus === 'OPEN',
    )
    expect(w.find('a[href="/account/teams/11/members"]').exists()).toBe(true)
    expect(w.find('.team-dissolution-form').exists()).toBe(true)
    if (recruitmentStatus === 'CLOSED') expect(w.text()).toContain('招募已关闭')
    w.unmount()
  },
)
