import { beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { mount, flushPromises } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { membershipApi, type Membership } from './api'
import List from './MembershipListPage.vue'
import Detail from './MembershipDetailPage.vue'
import Roster from './MemberRosterPage.vue'
vi.mock('./api', async (original) => ({
  ...(await original<typeof import('./api')>()),
  membershipApi: {
    list: vi.fn(),
    detail: vi.fn(),
    roster: vi.fn(),
    leave: vi.fn(),
    remove: vi.fn(),
  },
}))
const item: Membership = {
  membershipId: '51',
  teamId: '11',
  scopeId: '21',
  positionId: '31',
  roleSnapshot: 'MEMBER',
  currentCaptain: false,
  lifecycle: 'ACTIVE',
  teamVersion: 5,
  state: 'ACTIVE',
  joinedAt: '2026-11-13T00:00:00Z',
  leftAt: null,
  endReason: null,
}
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(membershipApi.detail).mockResolvedValue({ ...item })
  vi.mocked(membershipApi.list).mockImplementation(async (page) => ({
    items: [{ ...item }],
    page,
    size: 20,
    total: 21,
  }))
  vi.mocked(membershipApi.roster).mockResolvedValue({
    teamId: '11',
    teamVersion: 5,
    canManageMembers: false,
    page: 1,
    size: 20,
    total: 1,
    items: [
      {
        membershipId: '51',
        userId: '1',
        nickname: '<script>示例昵称</script>',
        role: 'MEMBER',
        positionId: '31',
        joinedAt: item.joinedAt,
      },
    ],
  })
  vi.mocked(membershipApi.leave).mockResolvedValue({
    membershipId: '51',
    teamId: '11',
    teamVersion: 6,
    state: 'EXITED',
  })
})
async function setup(path = '/account/team-memberships/51', signedIn = true) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (signedIn)
    session.user = {
      id: '1',
      email: 'member@example.test',
      nickname: '演示成员',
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
      { path: '/account/team-memberships', component: List },
      { path: '/account/team-memberships/:id', component: Detail },
      { path: '/account/teams/:id/members', component: Roster },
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
async function confirm(w: W) {
  await w.get('select').setValue('SCHEDULE_CHANGED')
  await w.get('input[type=checkbox]').setValue(true)
}
const fail = (status: number) =>
  new ApiError(status, { code: 'TEST', message: `测试错误${status}` })
it('roster links only other members to the exact cooperation window', async () => {
  const original = await membershipApi.roster('11', 1)
  vi.mocked(membershipApi.roster).mockResolvedValue({
    ...original,
    total: 2,
    items: [
      ...original.items,
      { ...original.items[0]!, membershipId: '52', userId: '2', nickname: '合成队友' },
    ],
  })
  const { w } = await setup('/account/teams/11/members')
  expect(w.find('a[href="/account/teams/11/cooperation-windows/2"]').exists()).toBe(true)
  expect(w.find('a[href="/account/teams/11/cooperation-windows/1"]').exists()).toBe(false)
})
it('reads own history and sends pagination without actor identity', async () => {
  const { w } = await setup('/account/team-memberships')
  expect(w.text()).toContain('团队 #11')
  await w
    .findAll('button')
    .find((b) => b.text() === '下一页')!
    .trigger('click')
  await flushPromises()
  expect(membershipApi.list).toHaveBeenLastCalledWith(2)
  w.unmount()
})
it('own ended membership retains a cooperation object entry without reopening the current roster', async () => {
  vi.mocked(membershipApi.detail).mockResolvedValue({
    ...item,
    state: 'EXITED',
    leftAt: '2026-11-20T00:00:00Z',
    endReason: '合成离队',
  })
  const { w } = await setup()
  expect(w.find('a[href="/account/teams/11/cooperation-partners"]').exists()).toBe(true)
  expect(w.find('a[href="/account/teams/11/members"]').exists()).toBe(false)
})
it('shows an actionable empty list', async () => {
  vi.mocked(membershipApi.list).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  const { w } = await setup('/account/team-memberships')
  expect(w.text()).toContain('还没有成员记录')
  w.unmount()
})
it('does not read private data while signed out', async () => {
  const { w } = await setup(undefined, false)
  expect(w.text()).toContain('登录后继续')
  expect(membershipApi.detail).not.toHaveBeenCalled()
  w.unmount()
})
it('requires reason and confirmation then saves the bound history and current version', async () => {
  const { w } = await setup()
  expect(w.get('button.el-button--danger').attributes('disabled')).toBeDefined()
  await confirm(w)
  vi.mocked(membershipApi.detail).mockResolvedValue({
    ...item,
    state: 'EXITED',
    leftAt: item.joinedAt,
    endReason: '可投入时间变化',
  })
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(membershipApi.leave).toHaveBeenCalledWith(
    '51',
    { expectedTeamVersion: 5, reasonCode: 'SCHEDULE_CHANGED' },
    expect.any(String),
  )
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).toContain('成员结束记录')
  w.unmount()
})
it('uses the same key and body after an uncertain network failure', async () => {
  vi.mocked(membershipApi.leave).mockRejectedValueOnce(fail(0))
  const { w } = await setup()
  await confirm(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(vi.mocked(membershipApi.leave).mock.calls[0]).toEqual(
    vi.mocked(membershipApi.leave).mock.calls[1],
  )
  w.unmount()
})
it('blocks a conflict until a successful reread and requires new confirmation', async () => {
  vi.mocked(membershipApi.leave).mockRejectedValueOnce(fail(409))
  const { w } = await setup()
  await confirm(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.get('fieldset').attributes('disabled')).toBeDefined()
  vi.mocked(membershipApi.detail).mockResolvedValue({ ...item, teamVersion: 6 })
  await w
    .findAll('button')
    .find((b) => b.text() === '读取最新成员记录')!
    .trigger('click')
  await flushPromises()
  expect(w.get('input').element.checked).toBe(false)
  await w.get('input').setValue(true)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(vi.mocked(membershipApi.leave).mock.calls[1]![1].expectedTeamVersion).toBe(6)
  w.unmount()
})
it('keeps a saved exit protected when reread fails', async () => {
  const { w } = await setup()
  await confirm(w)
  vi.mocked(membershipApi.detail).mockRejectedValue(fail(500))
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.text()).toContain('退出已保存')
  expect(w.find('form').exists()).toBe(false)
  expect(membershipApi.leave).toHaveBeenCalledTimes(1)
  w.unmount()
})
it.each([401, 403, 404])('hides private content after write status %s', async (status) => {
  vi.mocked(membershipApi.leave).mockRejectedValue(fail(status))
  const { w } = await setup()
  await confirm(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.find('.membership-content').exists()).toBe(false)
  w.unmount()
})
it.each([
  { currentCaptain: true, roleSnapshot: 'CAPTAIN' },
  { state: 'EXITED' },
  { state: 'REMOVED', endReason: '合作安排变化' },
  { state: 'ENDED', lifecycle: 'DISSOLVED' },
  { state: 'ENDED', lifecycle: 'COMPLETED' },
])('never shows exit form for protected or ended history %j', async (changes) => {
  vi.mocked(membershipApi.detail).mockResolvedValue({ ...item, ...changes })
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it('renders roster text safely and hides it when authorization is lost', async () => {
  const { w } = await setup('/account/teams/11/members')
  expect(w.text()).toContain('<script>示例昵称</script>')
  expect(w.find('script').exists()).toBe(false)
  vi.mocked(membershipApi.roster).mockRejectedValue(fail(404))
  await w
    .findAll('button')
    .find((b) => b.text() === '刷新队内名单')!
    .trigger('click')
  await flushPromises()
  expect(w.find('table').exists()).toBe(false)
  w.unmount()
})
it('clears private data on identity change', async () => {
  const { w, session } = await setup()
  session.user = null
  session.authGeneration++
  await flushPromises()
  expect(w.find('.membership-content').exists()).toBe(false)
  expect(w.text()).toContain('登录后继续')
  w.unmount()
})
it('does not apply a late write to another membership route', async () => {
  let finish!: () => void
  vi.mocked(membershipApi.leave).mockImplementationOnce(
    () =>
      new Promise((resolve) => {
        finish = () =>
          resolve({ membershipId: '51', teamId: '11', teamVersion: 6, state: 'EXITED' })
      }),
  )
  const { w, router } = await setup()
  await confirm(w)
  await w.get('form').trigger('submit')
  vi.mocked(membershipApi.detail).mockResolvedValue({ ...item, membershipId: '52' })
  await router.push('/account/team-memberships/52')
  await flushPromises()
  finish()
  await flushPromises()
  expect(w.text()).not.toContain('已退出站内团队，席位已释放')
  expect(w.get('select').element.value).toBe('')
  w.unmount()
})

const managedRoster = (page = 1) => ({
  teamId: '11',
  teamVersion: 5,
  canManageMembers: true,
  page,
  size: 20,
  total: page === 1 ? 1 : 21,
  items: [
    {
      membershipId: '61',
      userId: '2',
      nickname: '演示队友',
      role: 'MEMBER',
      positionId: '31',
      joinedAt: item.joinedAt,
    },
  ],
})
async function setupManager() {
  vi.mocked(membershipApi.roster).mockResolvedValue(managedRoster())
  vi.mocked(membershipApi.remove).mockResolvedValue({
    membershipId: '61',
    teamId: '11',
    teamVersion: 6,
    state: 'REMOVED',
  })
  return setup('/account/teams/11/members')
}
async function selectRemoval(w: W) {
  await w
    .findAll('button')
    .find((b) => b.text() === '移除成员')!
    .trigger('click')
  await w.get('textarea').setValue('合作安排调整')
  await w.get('input[type=checkbox]').setValue(true)
}
it('does not show management to ordinary members or administrators without capability', async () => {
  const { w, session } = await setup('/account/teams/11/members')
  session.user!.roles = ['ADMIN']
  await flushPromises()
  expect(w.find('.removal-form').exists()).toBe(false)
  expect(w.text()).not.toContain('成员管理')
  w.unmount()
})
it('requires selection reason and explicit confirmation then binds current history and version', async () => {
  const { w } = await setupManager()
  await w
    .findAll('button')
    .find((b) => b.text() === '移除成员')!
    .trigger('click')
  expect(w.get('.removal-form button').attributes('disabled')).toBeDefined()
  await w.get('textarea').setValue('合作安排调整')
  await w.get('input').setValue(true)
  vi.mocked(membershipApi.roster).mockResolvedValue({ ...managedRoster(), items: [], total: 0 })
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(membershipApi.remove).toHaveBeenCalledWith(
    '11',
    '61',
    { expectedTeamVersion: 5, reason: '合作安排调整' },
    expect.any(String),
  )
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).toContain('成员已移除')
  w.unmount()
})
it('retains the same removal request key after uncertain failure', async () => {
  const { w } = await setupManager()
  vi.mocked(membershipApi.remove).mockRejectedValueOnce(fail(0))
  await selectRemoval(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(vi.mocked(membershipApi.remove).mock.calls[0]).toEqual(
    vi.mocked(membershipApi.remove).mock.calls[1],
  )
  w.unmount()
})
it('blocks removal on conflict and requires fresh target selection', async () => {
  const { w } = await setupManager()
  vi.mocked(membershipApi.remove).mockRejectedValueOnce(fail(409))
  await selectRemoval(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.get('fieldset').attributes('disabled')).toBeDefined()
  await w
    .findAll('button')
    .find((b) => b.text() === '刷新队内名单')!
    .trigger('click')
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
  await w
    .findAll('button')
    .find((b) => b.text() === '移除成员')!
    .trigger('click')
  expect(w.get('input').element.checked).toBe(false)
  w.unmount()
})
it.each([401, 403, 404])('removal status %s hides previously read roster', async (status) => {
  const { w } = await setupManager()
  vi.mocked(membershipApi.remove).mockRejectedValueOnce(fail(status))
  await selectRemoval(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.find('table').exists()).toBe(false)
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it('does not repeat a successful removal when latest roster read fails', async () => {
  const { w } = await setupManager()
  await selectRemoval(w)
  vi.mocked(membershipApi.roster).mockRejectedValueOnce(fail(500))
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.text()).toContain('移除已保存，但最新名单未读取')
  expect(w.find('form').exists()).toBe(false)
  expect(membershipApi.remove).toHaveBeenCalledTimes(1)
  w.unmount()
})
it('ignores a late removal result after changing routes', async () => {
  const { w, router } = await setupManager()
  let finish!: () => void
  vi.mocked(membershipApi.remove).mockImplementationOnce(
    () =>
      new Promise((resolve) => {
        finish = () =>
          resolve({ membershipId: '61', teamId: '11', teamVersion: 6, state: 'REMOVED' })
      }),
  )
  await selectRemoval(w)
  await w.get('form').trigger('submit')
  expect(
    w
      .findAll('button')
      .find((b) => b.text() === '刷新队内名单')!
      .attributes('disabled'),
  ).toBeDefined()
  await router.push('/account/teams/22/members')
  await flushPromises()
  finish()
  await flushPromises()
  expect(w.text()).not.toContain('成员已移除')
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it('uses server management capability even when captain is not on current page', async () => {
  vi.mocked(membershipApi.roster).mockResolvedValue(managedRoster(2))
  const { w } = await setup('/account/teams/11/members')
  expect(w.text()).toContain('成员管理')
  expect(w.findAll('button').some((b) => b.text() === '移除成员')).toBe(true)
  w.unmount()
})

it('former captain can exit using current role while preserving joined-role history', async () => {
  vi.mocked(membershipApi.detail).mockResolvedValue({
    ...item,
    roleSnapshot: 'CAPTAIN',
    currentCaptain: false,
  })
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(true)
  expect(w.text()).toContain('入队时担任队长')
  w.unmount()
})
it('current captain cannot exit even if joined originally as ordinary member', async () => {
  vi.mocked(membershipApi.detail).mockResolvedValue({
    ...item,
    roleSnapshot: 'MEMBER',
    currentCaptain: true,
  })
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).toContain('队长不能直接退出')
  w.unmount()
})

it('keeps completed membership history distinct and read only', async () => {
  vi.mocked(membershipApi.detail).mockResolvedValue({
    ...item,
    state: 'ENDED',
    lifecycle: 'COMPLETED',
    leftAt: '2026-11-14T00:00:00Z',
  })
  const { w } = await setup()
  expect(w.text()).toContain('队长已标记站内合作完成')
  expect(w.text()).toContain('不自动取得评价资格')
  expect(w.text()).not.toContain('团队已解散')
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
