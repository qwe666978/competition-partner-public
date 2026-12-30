import { beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { mount, flushPromises } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { transferApi, type Transfer } from './api'
import { membershipApi } from '../memberships/api'
import { teamApi } from '../api'
import { draft } from '../recruitment/testFixtures'
import List from './TransferListPage.vue'
import Create from './TransferCreatePage.vue'
import Detail from './TransferDetailPage.vue'
vi.mock('./api', async (original) => ({
  ...(await original<typeof import('./api')>()),
  transferApi: { list: vi.fn(), detail: vi.fn(), create: vi.fn(), respond: vi.fn() },
}))
vi.mock('../memberships/api', () => ({ membershipApi: { roster: vi.fn() } }))
vi.mock('../api', () => ({ teamApi: { detail: vi.fn() } }))
const item: Transfer = {
  id: '71',
  teamId: '11',
  fromUserId: '1',
  toUserId: '2',
  fromMembershipId: '51',
  toMembershipId: '52',
  state: 'PENDING',
  version: 1,
  message: '<script>演示转让</script>',
  createdAt: '2026-11-14T00:00:00Z',
  expiresAt: '2026-11-15T00:00:00Z',
  deadlinePassed: false,
  contextValid: true,
  closedAt: null,
  closeReason: null,
}
const roster = {
  teamId: '11',
  teamVersion: 9,
  canManageMembers: true,
  page: 1,
  size: 20,
  total: 21,
  items: [
    {
      membershipId: '51',
      userId: '1',
      nickname: '队长',
      role: 'CAPTAIN',
      positionId: '41',
      joinedAt: item.createdAt,
    },
    {
      membershipId: '52',
      userId: '2',
      nickname: '演示成员',
      role: 'MEMBER',
      positionId: '42',
      joinedAt: item.createdAt,
    },
  ],
}
const fail = (status: number) =>
  new ApiError(status, { code: 'TEST', message: `测试错误${status}` })
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(transferApi.detail).mockResolvedValue({ ...item })
  vi.mocked(transferApi.list).mockImplementation(async (page) => ({
    items: [{ ...item }],
    page,
    size: 20,
    total: 21,
  }))
  vi.mocked(transferApi.create).mockResolvedValue({
    id: '71',
    teamId: '11',
    version: 1,
    state: 'PENDING',
  })
  vi.mocked(transferApi.respond).mockResolvedValue({
    id: '71',
    teamId: '11',
    version: 2,
    state: 'ACCEPTED',
    teamVersion: 10,
  })
  vi.mocked(teamApi.detail).mockResolvedValue({ ...draft.team, memberCount: 2, version: 9 })
  vi.mocked(membershipApi.roster).mockResolvedValue(structuredClone(roster))
})
async function setup(path = '/account/captain-transfers/71', user: string | null = '2') {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (user)
    session.user = {
      id: user,
      email: 'transfer@example.test',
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
      { path: '/account/captain-transfers', component: List },
      { path: '/account/captain-transfers/:id', component: Detail },
      { path: '/account/teams/:id/captain-transfer', component: Create },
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
async function confirm(w: W, action = 'accept') {
  if (w.find('#transfer-target').exists()) {
    await w.get('select').setValue('52')
    await w.get('textarea').setValue('  交接说明  ')
  } else {
    if (w.find('select').exists()) await w.get('select').setValue(action)
    await w.get('textarea').setValue('  明确回应  ')
  }
  await w.get('input[type=checkbox]').setValue(true)
}
async function submit(w: W) {
  await w.get('form').trigger('submit')
  await flushPromises()
}
async function refresh(w: W) {
  await w
    .findAll('button')
    .find((b) => b.text().startsWith('读取最新'))!
    .trigger('click')
  await flushPromises()
}
it('lists only participant records with bounded pagination and no message preview', async () => {
  const { w } = await setup('/account/captain-transfers')
  expect(w.text()).toContain('本人收到')
  expect(w.text()).not.toContain('演示转让')
  await w
    .findAll('button')
    .find((b) => b.text() === '下一页')!
    .trigger('click')
  await flushPromises()
  expect(transferApi.list).toHaveBeenLastCalledWith(2)
  w.unmount()
})
it('offers an empty history state', async () => {
  vi.mocked(transferApi.list).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  const { w } = await setup('/account/captain-transfers')
  expect(w.text()).toContain('还没有转让记录')
  w.unmount()
})
it.each([
  '/account/captain-transfers',
  '/account/captain-transfers/71',
  '/account/teams/11/captain-transfer',
])('does not read private data for guests at %s', async (path) => {
  const { w } = await setup(path, null)
  expect(w.text()).toContain('登录后继续')
  expect(transferApi.detail).not.toHaveBeenCalled()
  expect(transferApi.list).not.toHaveBeenCalled()
  expect(teamApi.detail).not.toHaveBeenCalled()
  w.unmount()
})
it('requires a current ordinary member and explicit confirmation then creates with current roster version', async () => {
  const { w } = await setup('/account/teams/11/captain-transfer', '1')
  expect(w.findAll('option')).toHaveLength(2)
  await submit(w)
  expect(transferApi.create).not.toHaveBeenCalled()
  await confirm(w)
  await submit(w)
  expect(transferApi.create).toHaveBeenCalledWith(
    '11',
    { expectedTeamVersion: 9, targetMembershipId: '52', message: '交接说明' },
    expect.any(String),
  )
  expect(w.text()).toContain('当前队长尚未更换')
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it.each([{ canManageMembers: false }, { teamVersion: 0 }])(
  'refuses noncaptain or invalid team version %j',
  async (patch) => {
    vi.mocked(membershipApi.roster).mockResolvedValue({ ...roster, ...patch })
    const { w } = await setup('/account/teams/11/captain-transfer', '1')
    expect(w.find('form').exists()).toBe(false)
    w.unmount()
  },
)
it('member pagination clears selected target and acknowledgment', async () => {
  const { w } = await setup('/account/teams/11/captain-transfer', '1')
  await confirm(w)
  await w
    .findAll('button')
    .find((b) => b.text() === '下一页成员')!
    .trigger('click')
  await flushPromises()
  expect(membershipApi.roster).toHaveBeenLastCalledWith('11', 2)
  expect(w.get('select').element).toHaveProperty('value', '')
  expect(w.get('input').element).toHaveProperty('checked', false)
  w.unmount()
})
it('recipient explicitly accepts using latest roster version and server-bound request version', async () => {
  const { w } = await setup()
  expect(w.text()).toContain('<script>演示转让</script>')
  expect(w.find('script').exists()).toBe(false)
  await submit(w)
  expect(transferApi.respond).not.toHaveBeenCalled()
  await confirm(w)
  vi.mocked(transferApi.detail).mockResolvedValue({
    ...item,
    state: 'ACCEPTED',
    version: 2,
    closeReason: '已同意',
    closedAt: item.createdAt,
  })
  await submit(w)
  expect(transferApi.respond).toHaveBeenCalledWith(
    '71',
    'accept',
    { expectedVersion: 1, expectedTeamVersion: 9, reason: '明确回应', confirmed: true },
    expect.any(String),
  )
  expect(w.text()).toContain('已接任队长')
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it.each([
  ['1', 'withdraw'],
  ['2', 'reject'],
])('participant %s can %s without an acceptance version', async (user, action) => {
  const { w } = await setup(undefined, user)
  await confirm(w, action)
  await submit(w)
  expect(transferApi.respond).toHaveBeenCalledWith(
    '71',
    action,
    { expectedVersion: 1, reason: '明确回应' },
    expect.any(String),
  )
  w.unmount()
})
it.each([{ deadlinePassed: true }, { contextValid: false }])(
  'cannot accept expired or invalid context %j but can reject',
  async (patch) => {
    vi.mocked(transferApi.detail).mockResolvedValue({ ...item, ...patch })
    const { w } = await setup()
    expect(w.get('option[value=accept]').attributes('disabled')).toBeDefined()
    await confirm(w, 'accept')
    await submit(w)
    expect(transferApi.respond).not.toHaveBeenCalled()
    await confirm(w, 'reject')
    await submit(w)
    expect(transferApi.respond).toHaveBeenCalledTimes(1)
    w.unmount()
  },
)
it('roster failure preserves own history and rejection but disables acceptance', async () => {
  vi.mocked(membershipApi.roster).mockRejectedValue(fail(404))
  const { w } = await setup()
  expect(w.text()).toContain('最新队内信息暂不可读')
  expect(w.get('option[value=accept]').attributes('disabled')).toBeDefined()
  await confirm(w, 'reject')
  await submit(w)
  expect(transferApi.respond).toHaveBeenCalledTimes(1)
  w.unmount()
})
it.each([401, 403, 404])('private read %s hides transfer and form', async (status) => {
  vi.mocked(transferApi.detail).mockRejectedValue(fail(status))
  const { w } = await setup()
  expect(w.text()).not.toContain('演示转让')
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it.each([401, 403])('roster auth failure %s hides private transfer', async (status) => {
  vi.mocked(membershipApi.roster).mockRejectedValue(fail(status))
  const { w } = await setup()
  expect(w.text()).not.toContain('演示转让')
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it.each(['create', 'accept'])('uncertain %s retries identical key and body', async (action) => {
  const mock = action === 'create' ? vi.mocked(transferApi.create) : vi.mocked(transferApi.respond)
  mock.mockRejectedValueOnce(fail(0))
  const { w } = await setup(
    action === 'create' ? '/account/teams/11/captain-transfer' : undefined,
    action === 'create' ? '1' : '2',
  )
  await confirm(w)
  await submit(w)
  await submit(w)
  expect(mock.mock.calls[0]).toEqual(mock.mock.calls[1])
  w.unmount()
})
it.each(['create', 'accept'])(
  '%s conflict blocks writes until reread and fresh confirmation',
  async (action) => {
    const mock =
      action === 'create' ? vi.mocked(transferApi.create) : vi.mocked(transferApi.respond)
    mock.mockRejectedValueOnce(fail(409))
    const { w } = await setup(
      action === 'create' ? '/account/teams/11/captain-transfer' : undefined,
      action === 'create' ? '1' : '2',
    )
    await confirm(w)
    await submit(w)
    await submit(w)
    expect(mock).toHaveBeenCalledTimes(1)
    expect(w.get('fieldset').attributes('disabled')).toBeDefined()
    await refresh(w)
    expect(w.get('input').element).toHaveProperty('checked', false)
    await submit(w)
    expect(mock).toHaveBeenCalledTimes(1)
    w.unmount()
  },
)
it.each([401, 403, 404])('write %s hides sensitive snapshot', async (status) => {
  vi.mocked(transferApi.respond).mockRejectedValueOnce(fail(status))
  const { w } = await setup()
  await confirm(w)
  await submit(w)
  expect(w.text()).not.toContain('演示转让')
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it('saved write with failed reload never offers repeated submission', async () => {
  const { w } = await setup()
  await confirm(w)
  vi.mocked(transferApi.detail).mockRejectedValue(fail(0))
  await submit(w)
  expect(w.text()).toContain('操作已保存，但最新记录未读取')
  expect(w.find('form').exists()).toBe(false)
  expect(transferApi.respond).toHaveBeenCalledTimes(1)
  w.unmount()
})
it.each(['identity', 'route'])('late acceptance cannot leak across %s change', async (change) => {
  let resolve!: (v: Awaited<ReturnType<typeof transferApi.respond>>) => void
  vi.mocked(transferApi.respond).mockReturnValueOnce(
    new Promise((done) => {
      resolve = done
    }),
  )
  const { w, session, router } = await setup()
  await confirm(w)
  await submit(w)
  if (change === 'identity') session.user = { ...session.user!, id: '3' }
  else await router.push('/account/captain-transfers/72')
  await flushPromises()
  resolve({ id: '71', teamId: '11', state: 'ACCEPTED', version: 2 })
  await flushPromises()
  expect(w.text()).not.toContain('已接任队长')
  w.unmount()
})
it('terminal history cannot repeat an action', async () => {
  vi.mocked(transferApi.detail).mockResolvedValue({
    ...item,
    state: 'ACCEPTED',
    closedAt: item.createdAt,
    closeReason: '转让完成',
  })
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).toContain('后续角色以当前队伍为准')
  w.unmount()
})
it.each(['create', 'accept'])(
  'overlong %s explanation is rejected by submit handler',
  async (action) => {
    const { w } = await setup(
      action === 'create' ? '/account/teams/11/captain-transfer' : undefined,
      action === 'create' ? '1' : '2',
    )
    await confirm(w)
    await w.get('textarea').setValue('长'.repeat(801))
    await w.get('input').setValue(true)
    await submit(w)
    expect(transferApi.create).not.toHaveBeenCalled()
    expect(transferApi.respond).not.toHaveBeenCalled()
    w.unmount()
  },
)
