import { beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { mount, flushPromises } from '@vue/test-utils'
import type { Component } from 'vue'
import type { UserProfile } from '../auth/types'
import { useSessionStore } from '../../stores/session'
import { ApiError } from '../../api/http'
import { teamApi, type Team } from './api'
import { moderationApi } from '../competition/moderation/api'
import type { PublicCompetition } from '../competition/moderation/types'
import TeamListPage from './TeamListPage.vue'
import TeamCreatePage from './TeamCreatePage.vue'
import TeamDetailPage from './TeamDetailPage.vue'
vi.mock('./api', () => ({
  teamApi: { list: vi.fn(), detail: vi.fn(), create: vi.fn(), dissolve: vi.fn() },
}))
vi.mock('../competition/moderation/api', () => ({ moderationApi: { publicDetail: vi.fn() } }))
const user: UserProfile = {
  id: '1',
  email: 'team-ui@example.test',
  nickname: '测试者',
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
const team: Team = {
  id: '11',
  scopeId: '21',
  competitionRevisionId: '31',
  name: '权限隔离专用合成团队',
  goal: '合作目标',
  capacity: 3,
  recruitmentDeadline: '2099-01-01T00:00:00Z',
  reviewStatus: 'DRAFT',
  recruitmentStatus: 'OPEN',
  lifecycle: 'ACTIVE',
  version: 1,
  memberCount: 1,
  createdAt: '2026-11-11T00:00:00Z',
  endedAt: null,
  endReason: null,
}
const competition: PublicCompetition = {
  id: '21',
  revisionId: '31',
  revisionNo: 2,
  identity: {
    seriesName: '演示',
    organizer: '演示',
    editionCode: 'test',
    editionName: '演示届次',
    scopeCode: 'MAIN',
    scopeName: null,
  },
  content: {
    title: '非真实赛事',
    categoryCode: 'TECHNOLOGY',
    summary: '演示',
    eligibilityText: '<img src=x onerror=alert(1)>',
    entryMode: 'TEAM',
    minMembers: 2,
    maxMembers: 5,
    locationMode: 'ONLINE',
    locationText: null,
    registrationOpensAt: null,
    registrationClosesAt: '2099-02-01T00:00:00Z',
    startsAt: null,
    endsAt: null,
    timeZone: 'Asia/Shanghai',
    announcementUrl: null,
    registrationUrl: null,
    sourceObservedAt: null,
  },
  announcementHost: null,
  registrationHost: null,
  sourceVerifiedAt: '2026-11-11T00:00:00Z',
  registrationStatus: 'UNKNOWN',
  evaluatedAt: '2026-11-11T00:00:00Z',
  links: [],
}
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(teamApi.list).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  vi.mocked(teamApi.detail).mockResolvedValue(structuredClone(team))
  vi.mocked(moderationApi.publicDetail).mockResolvedValue(structuredClone(competition))
  vi.mocked(teamApi.create).mockResolvedValue({ id: '11', version: 1, lifecycle: 'ACTIVE' })
  vi.mocked(teamApi.dissolve).mockResolvedValue({ id: '11', version: 2, lifecycle: 'DISSOLVED' })
})
async function setup(component: Component, signedIn = true) {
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
  const wrapper = mount(component, { global: { plugins: [pinia, router] } })
  await flushPromises()
  return { wrapper, session, router }
}
type Wrapper = Awaited<ReturnType<typeof setup>>['wrapper']
async function fillCreate(w: Wrapper) {
  await w.get('#team-name').setValue('团队')
  await w.get('#team-goal').setValue('目标')
  await w.get('#team-deadline').setValue('2099-01-01T12:00')
  await w.get('[type=checkbox]').setValue(true)
}
async function fillDissolve(w: Wrapper) {
  await w.get('textarea').setValue('主动解散')
  for (const box of w.findAll('[type=checkbox]')) await box.setValue(true)
}
function pending<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((done) => {
    resolve = done
  })
  return { promise, resolve }
}
it('private pages do not read data for guests', async () => {
  for (const page of [TeamListPage, TeamCreatePage, TeamDetailPage]) {
    const { wrapper } = await setup(page, false)
    expect(wrapper.text()).toContain('登录后继续')
    wrapper.unmount()
  }
  expect(teamApi.list).not.toHaveBeenCalled()
  expect(teamApi.detail).not.toHaveBeenCalled()
  expect(moderationApi.publicDetail).not.toHaveBeenCalled()
})
it('empty list and pagination are distinct and recover from read errors', async () => {
  const { wrapper: w } = await setup(TeamListPage)
  expect(w.text()).toContain('还没有团队记录')
  vi.mocked(teamApi.list).mockRejectedValueOnce(new Error('读取失败'))
  await w.findAll('button')[0]!.trigger('click')
  await flushPromises()
  expect(w.text()).toContain('暂时无法读取资料')
  vi.mocked(teamApi.list).mockResolvedValue({ items: [team], page: 1, size: 20, total: 21 })
  await w
    .findAll('button')
    .find((b) => b.text() === '重新加载')!
    .trigger('click')
  await flushPromises()
  await w
    .findAll('button')
    .find((b) => b.text() === '下一页')!
    .trigger('click')
  await flushPromises()
  expect(teamApi.list).toHaveBeenLastCalledWith(2)
  w.unmount()
})
it('creation requires explicit acknowledgement and submits reviewed revision', async () => {
  const { wrapper: w } = await setup(TeamCreatePage)
  expect(w.find('img').exists()).toBe(false)
  expect(w.get('[type=checkbox]').element).toHaveProperty('checked', false)
  await w.get('form').trigger('submit')
  expect(teamApi.create).not.toHaveBeenCalled()
  await fillCreate(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(teamApi.create).toHaveBeenCalledWith(
    '11',
    expect.objectContaining({
      expectedCompetitionRevisionId: 31,
      capacity: 2,
      eligibilityAcknowledged: true,
    }),
    expect.any(String),
  )
  expect(w.text()).toContain('私有团队已创建')
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it('personal events and missing deadline do not show a creation form', async () => {
  for (const content of [{ entryMode: 'INDIVIDUAL' as const }, { registrationClosesAt: null }]) {
    vi.mocked(moderationApi.publicDetail).mockResolvedValue({
      ...competition,
      content: { ...competition.content, ...content },
    })
    const { wrapper: w } = await setup(TeamCreatePage)
    expect(w.find('form').exists()).toBe(false)
    expect(w.text()).toContain('不支持创建')
    w.unmount()
  }
})
it('invalid capacity and past deadline never call the write API', async () => {
  const { wrapper: w } = await setup(TeamCreatePage)
  await fillCreate(w)
  await w.get('#team-capacity').setValue(9)
  await w.get('form').trigger('submit')
  expect(teamApi.create).not.toHaveBeenCalled()
  await w.get('#team-capacity').setValue(3)
  await w.get('#team-deadline').setValue('2000-01-01T12:00')
  await w.get('form').trigger('submit')
  expect(teamApi.create).not.toHaveBeenCalled()
  w.unmount()
})
it('uncertain create retries the same key', async () => {
  vi.mocked(teamApi.create).mockRejectedValueOnce(new Error('网络失败'))
  const { wrapper: w } = await setup(TeamCreatePage)
  await fillCreate(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  const key = vi.mocked(teamApi.create).mock.calls[0]![2]
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(vi.mocked(teamApi.create).mock.calls[1]![2]).toBe(key)
  w.unmount()
})
it('create conflicts require explicit reread and renewed acknowledgement', async () => {
  vi.mocked(teamApi.create).mockRejectedValue(
    new ApiError(409, { code: 'TEAM_STATE_CONFLICT', message: '已占用' }),
  )
  const { wrapper: w } = await setup(TeamCreatePage)
  await fillCreate(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  await w.get('form').trigger('submit')
  expect(teamApi.create).toHaveBeenCalledTimes(1)
  await w
    .findAll('button')
    .find((b) => b.text() === '重新读取赛事')!
    .trigger('click')
  await flushPromises()
  expect(w.get('[type=checkbox]').element).toHaveProperty('checked', false)
  w.unmount()
})
it('late creation success cannot leak into a switched identity', async () => {
  const d = pending<{ id: string; version: number; lifecycle: string }>()
  vi.mocked(teamApi.create).mockReturnValue(d.promise)
  const { wrapper: w, session } = await setup(TeamCreatePage)
  await fillCreate(w)
  await w.get('form').trigger('submit')
  session.user = { ...user, id: '2' }
  await flushPromises()
  d.resolve({ id: '99', version: 1, lifecycle: 'ACTIVE' })
  await flushPromises()
  expect(w.text()).not.toContain('私有团队已创建')
  expect(w.get('#team-name').element).toHaveProperty('value', '')
  w.unmount()
})
it('dissolution requires confirmation and the current version', async () => {
  const { wrapper: w } = await setup(TeamDetailPage)
  await w.get('form').trigger('submit')
  expect(teamApi.dissolve).not.toHaveBeenCalled()
  await fillDissolve(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(teamApi.dissolve).toHaveBeenCalledWith(
    '11',
    { expectedVersion: 1, reason: '主动解散' },
    expect.any(String),
  )
  w.unmount()
})
it('saved dissolution followed by read failure cannot submit twice', async () => {
  const { wrapper: w } = await setup(TeamDetailPage)
  await fillDissolve(w)
  vi.mocked(teamApi.detail).mockRejectedValueOnce(new Error('读取失败'))
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.text()).toContain('解散已保存')
  expect(w.find('form').exists()).toBe(false)
  expect(teamApi.dissolve).toHaveBeenCalledTimes(1)
  w.unmount()
})
it('dissolution conflict requires reread and fresh confirmation', async () => {
  vi.mocked(teamApi.dissolve).mockRejectedValue(
    new ApiError(409, { code: 'TEAM_STATE_CONFLICT', message: '已变化' }),
  )
  const { wrapper: w } = await setup(TeamDetailPage)
  await fillDissolve(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  await w.get('form').trigger('submit')
  expect(teamApi.dissolve).toHaveBeenCalledTimes(1)
  await w
    .findAll('button')
    .find((b) => b.text() === '读取最新团队')!
    .trigger('click')
  await flushPromises()
  expect(w.get('[type=checkbox]').element).toHaveProperty('checked', false)
  w.unmount()
})
it('dissolved history is escaped and never offers dissolution again', async () => {
  vi.mocked(teamApi.detail).mockResolvedValue({
    ...team,
    lifecycle: 'DISSOLVED',
    memberCount: 0,
    endReason: '<script>alert(1)</script>',
  })
  const { wrapper: w } = await setup(TeamDetailPage)
  expect(w.text()).toContain('<script>alert(1)</script>')
  expect(w.find('script').exists()).toBe(false)
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it('404 hides private team content', async () => {
  vi.mocked(teamApi.detail).mockRejectedValue(
    new ApiError(404, { code: 'NOT_FOUND', message: '未找到' }),
  )
  const { wrapper: w } = await setup(TeamDetailPage)
  expect(w.text()).toContain('未找到可访问的资料')
  expect(w.text()).not.toContain(team.goal)
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})

it.each([2, 3])(
  'shows the actual %i affected members before multi-member dissolution',
  async (memberCount) => {
    vi.mocked(teamApi.detail).mockResolvedValue({ ...team, memberCount })
    const { wrapper: w } = await setup(TeamDetailPage)
    expect(w.text()).toContain(`当前将结束 ${memberCount} 人的有效成员关系（含队长）`)
    expect(w.text()).toContain('待处理申请、邀请和队长转让失效')
    expect(w.text()).toContain('这不代表官方退赛')
    expect(w.findAll('[type=checkbox]')).toHaveLength(2)
    for (const box of w.findAll('[type=checkbox]'))
      expect(box.element).toHaveProperty('checked', false)
    await fillDissolve(w)
    await w.get('form').trigger('submit')
    await flushPromises()
    expect(teamApi.dissolve).toHaveBeenCalledWith(
      '11',
      { expectedVersion: 1, reason: '主动解散' },
      expect.any(String),
    )
    expect(w.find('form').exists()).toBe(false)
    w.unmount()
  },
)
it('one confirmation is insufficient in either direction', async () => {
  const { wrapper: w } = await setup(TeamDetailPage)
  await w.get('textarea').setValue('明确结束')
  const boxes = w.findAll('[type=checkbox]')
  await boxes[0]!.setValue(true)
  await w.get('form').trigger('submit')
  expect(teamApi.dissolve).not.toHaveBeenCalled()
  await boxes[0]!.setValue(false)
  await boxes[1]!.setValue(true)
  await w.get('form').trigger('submit')
  expect(teamApi.dissolve).not.toHaveBeenCalled()
  w.unmount()
})
it('editing the reason resets both confirmations and rejects oversized programmatic input', async () => {
  const { wrapper: w } = await setup(TeamDetailPage)
  await fillDissolve(w)
  await w.get('textarea').setValue('修改后的说明')
  for (const box of w.findAll('[type=checkbox]'))
    expect(box.element).toHaveProperty('checked', false)
  await w.get('form').trigger('submit')
  expect(teamApi.dissolve).not.toHaveBeenCalled()
  await w.get('textarea').setValue('长'.repeat(801))
  for (const box of w.findAll('[type=checkbox]')) await box.setValue(true)
  await w.get('form').trigger('submit')
  expect(teamApi.dissolve).not.toHaveBeenCalled()
  await w.get('textarea').setValue('   ')
  for (const box of w.findAll('[type=checkbox]')) await box.setValue(true)
  await w.get('form').trigger('submit')
  expect(teamApi.dissolve).not.toHaveBeenCalled()
  w.unmount()
})
it('rereading a changed member count binds fresh confirmation to the new version', async () => {
  const { wrapper: w } = await setup(TeamDetailPage)
  await fillDissolve(w)
  vi.mocked(teamApi.detail).mockResolvedValue({ ...team, memberCount: 3, version: 8 })
  await w
    .findAll('button')
    .find((b) => b.text() === '读取最新团队')!
    .trigger('click')
  await flushPromises()
  expect(w.text()).toContain('当前将结束 3 人')
  for (const box of w.findAll('[type=checkbox]'))
    expect(box.element).toHaveProperty('checked', false)
  await w.get('form').trigger('submit')
  expect(teamApi.dissolve).not.toHaveBeenCalled()
  await fillDissolve(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(teamApi.dissolve).toHaveBeenCalledWith(
    '11',
    { expectedVersion: 8, reason: '主动解散' },
    expect.any(String),
  )
  w.unmount()
})
it('blocks duplicate writes and manual rereads while saving', async () => {
  const d = pending<{ id: string; version: number; lifecycle: string }>()
  vi.mocked(teamApi.dissolve).mockReturnValue(d.promise)
  const { wrapper: w } = await setup(TeamDetailPage)
  await fillDissolve(w)
  await w.get('form').trigger('submit')
  await w.get('form').trigger('submit')
  await w
    .findAll('button')
    .find((b) => b.text() === '读取最新团队')!
    .trigger('click')
  expect(teamApi.dissolve).toHaveBeenCalledTimes(1)
  expect(teamApi.detail).toHaveBeenCalledTimes(1)
  d.resolve({ id: '11', version: 2, lifecycle: 'DISSOLVED' })
  await flushPromises()
  w.unmount()
})
it('retries an uncertain dissolution with the original body and key', async () => {
  vi.mocked(teamApi.dissolve).mockRejectedValueOnce(new Error('网络中断'))
  const { wrapper: w } = await setup(TeamDetailPage)
  await fillDissolve(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  const original = vi.mocked(teamApi.dissolve).mock.calls[0]!
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(vi.mocked(teamApi.dissolve).mock.calls[1]).toEqual(original)
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it('a changed reason requires renewed consent and receives a different key', async () => {
  vi.mocked(teamApi.dissolve).mockRejectedValueOnce(new Error('未知结果'))
  const { wrapper: w } = await setup(TeamDetailPage)
  await fillDissolve(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  const originalKey = vi.mocked(teamApi.dissolve).mock.calls[0]![2]
  await w.get('textarea').setValue('补充后的说明')
  await w.get('form').trigger('submit')
  expect(teamApi.dissolve).toHaveBeenCalledTimes(1)
  for (const box of w.findAll('[type=checkbox]')) await box.setValue(true)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(vi.mocked(teamApi.dissolve).mock.calls[1]![2]).not.toBe(originalKey)
  w.unmount()
})
it.each([401, 403, 404])('hides private content after write returns %i', async (status) => {
  vi.mocked(teamApi.dissolve).mockRejectedValueOnce(
    new ApiError(status, { code: 'NOT_FOUND', message: '不可继续' }),
  )
  const { wrapper: w } = await setup(TeamDetailPage)
  await fillDissolve(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain(team.goal)
  expect(w.text()).not.toContain(team.name)
  expect(teamApi.dissolve).toHaveBeenCalledTimes(1)
  w.unmount()
})
it.each([401, 403, 404])(
  'never offers dissolution after a private read returns %i',
  async (status) => {
    vi.mocked(teamApi.detail).mockRejectedValueOnce(
      new ApiError(status, { code: 'NOT_FOUND', message: '不可读取' }),
    )
    const { wrapper: w } = await setup(TeamDetailPage)
    expect(w.find('form').exists()).toBe(false)
    expect(w.text()).not.toContain(team.name)
    expect(teamApi.dissolve).not.toHaveBeenCalled()
    w.unmount()
  },
)
it.each(['identity', 'authentication', 'route'])(
  'ignores a late dissolution response after changing %s',
  async (change) => {
    const d = pending<{ id: string; version: number; lifecycle: string }>()
    vi.mocked(teamApi.dissolve).mockReturnValue(d.promise)
    const { wrapper: w, session, router } = await setup(TeamDetailPage)
    await fillDissolve(w)
    await w.get('form').trigger('submit')
    if (change === 'identity') session.user = { ...user, id: '2' }
    else if (change === 'authentication') session.authGeneration++
    else await router.push('/test/12')
    await flushPromises()
    d.resolve({ id: '11', version: 2, lifecycle: 'DISSOLVED' })
    await flushPromises()
    expect(w.text()).not.toContain('团队已解散，所有有效成员资格')
    expect(w.get('textarea').element).toHaveProperty('value', '')
    for (const box of w.findAll('[type=checkbox]'))
      expect(box.element).toHaveProperty('checked', false)
    w.unmount()
  },
)
it.each([{ memberCount: 0 }, { lifecycle: 'UNKNOWN' }])(
  'fails closed for an unsupported team context %j',
  async (change) => {
    vi.mocked(teamApi.detail).mockResolvedValue({ ...team, ...change })
    const { wrapper: w } = await setup(TeamDetailPage)
    expect(w.find('form').exists()).toBe(false)
    expect(teamApi.dissolve).not.toHaveBeenCalled()
    w.unmount()
  },
)
it('shows loading without an old actionable form', async () => {
  const d = pending<Team>()
  vi.mocked(teamApi.detail).mockReturnValueOnce(d.promise)
  const { wrapper: w } = await setup(TeamDetailPage)
  expect(w.find('form').exists()).toBe(false)
  expect(w.find('[aria-label="正在读取资料"]').exists()).toBe(true)
  d.resolve({ ...team, memberCount: 2 })
  await flushPromises()
  expect(w.find('form').exists()).toBe(true)
  w.unmount()
})
it('a failed conflict reread cannot unlock the operation', async () => {
  vi.mocked(teamApi.dissolve).mockRejectedValueOnce(
    new ApiError(409, { code: 'TEAM_STATE_CONFLICT', message: '已变化' }),
  )
  const { wrapper: w } = await setup(TeamDetailPage)
  await fillDissolve(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  vi.mocked(teamApi.detail).mockRejectedValueOnce(new Error('读取失败'))
  await w
    .findAll('button')
    .find((b) => b.text() === '读取最新团队')!
    .trigger('click')
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
  expect(teamApi.dissolve).toHaveBeenCalledTimes(1)
  await w
    .findAll('button')
    .find((b) => b.text() === '读取最新团队')!
    .trigger('click')
  await flushPromises()
  for (const box of w.findAll('[type=checkbox]'))
    expect(box.element).toHaveProperty('checked', false)
  await w.get('form').trigger('submit')
  expect(teamApi.dissolve).toHaveBeenCalledTimes(1)
  w.unmount()
})
it('a known saved write stays locked even if a reread unexpectedly returns ACTIVE', async () => {
  const { wrapper: w } = await setup(TeamDetailPage)
  await fillDissolve(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  await w
    .findAll('button')
    .find((b) => b.text() === '读取最新团队')!
    .trigger('click')
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
  expect(teamApi.dissolve).toHaveBeenCalledTimes(1)
  w.unmount()
})
it('successful recovery after a saved write shows success without reopening the form', async () => {
  const { wrapper: w } = await setup(TeamDetailPage)
  await fillDissolve(w)
  vi.mocked(teamApi.detail).mockRejectedValueOnce(new Error('暂时读取失败'))
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.text()).toContain('解散已保存')
  vi.mocked(teamApi.detail).mockResolvedValue({
    ...team,
    lifecycle: 'DISSOLVED',
    memberCount: 0,
    version: 2,
    endReason: '主动解散',
  })
  await w
    .findAll('button')
    .find((b) => b.text() === '读取最新团队')!
    .trigger('click')
  await flushPromises()
  expect(w.find('.el-alert--success').exists()).toBe(true)
  expect(w.text()).toContain('团队已解散，所有有效成员资格已释放')
  expect(w.find('form').exists()).toBe(false)
  expect(teamApi.dissolve).toHaveBeenCalledTimes(1)
  w.unmount()
})

it('distinguishes completed cooperation from dissolution and escapes its private reason', async () => {
  vi.mocked(teamApi.detail).mockResolvedValue({
    ...team,
    lifecycle: 'COMPLETED',
    recruitmentStatus: 'CLOSED',
    memberCount: 0,
    endReason: '<img src=x onerror=alert(1)>',
    endedAt: '2026-11-14T00:00:00Z',
  })
  const { wrapper: w } = await setup(TeamDetailPage)
  expect(w.text()).toContain('队长已标记站内合作完成')
  expect(w.text()).toContain('不是官方参赛或获奖证明')
  expect(w.text()).toContain('<img src=x onerror=alert(1)>')
  expect(w.text()).not.toContain('解散记录')
  expect(w.find('form').exists()).toBe(false)
  expect(w.find('img').exists()).toBe(false)
  expect(teamApi.dissolve).not.toHaveBeenCalled()
  w.unmount()
})
it.each(['COMPLETED', 'UNKNOWN'])(
  'does not mislabel %s in private team lists as dissolved',
  async (lifecycle) => {
    vi.mocked(teamApi.list).mockResolvedValue({
      items: [{ ...team, lifecycle, memberCount: 0 }],
      page: 1,
      size: 20,
      total: 1,
    })
    const { wrapper: w } = await setup(TeamListPage)
    expect(w.text()).toContain(lifecycle === 'COMPLETED' ? '队长已标记站内合作完成' : '状态待确认')
    expect(w.text()).not.toContain('已解散')
    w.unmount()
  },
)

it.each([
  { lifecycle: 'ACTIVE', recruitmentStatus: 'OPEN', visible: true },
  { lifecycle: 'ACTIVE', recruitmentStatus: 'CLOSED', visible: true },
  { lifecycle: 'COMPLETED', recruitmentStatus: 'CLOSED', visible: false },
  { lifecycle: 'DISSOLVED', recruitmentStatus: 'CLOSED', visible: false },
  { lifecycle: 'ACTIVE', recruitmentStatus: 'UNKNOWN', visible: false },
])(
  'completion navigation respects lifecycle and known recruitment state %j',
  async ({ lifecycle, recruitmentStatus, visible }) => {
    vi.mocked(teamApi.detail).mockResolvedValue({ ...team, lifecycle, recruitmentStatus })
    const { wrapper: w } = await setup(TeamDetailPage)
    expect(w.find('a[href="/account/teams/11/complete"]').exists()).toBe(visible)
    w.unmount()
  },
)
