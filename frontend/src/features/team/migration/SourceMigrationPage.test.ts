import { beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { mount, flushPromises } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import type { UserProfile } from '../../auth/types'
import { ApiError } from '../../../api/http'
import { migrationApi } from './api'
import { context, migrated, receipt } from './testFixtures'
import type { MigrationContext, MigrationReceipt } from './types'
import Page from './SourceMigrationPage.vue'
vi.mock('./api', () => ({ migrationApi: { context: vi.fn(), migrate: vi.fn() } }))
const user: UserProfile = {
  id: '1',
  email: 'synthetic-migration@example.test',
  nickname: '合成队长',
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
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(migrationApi.context).mockResolvedValue(structuredClone(context))
  vi.mocked(migrationApi.migrate).mockResolvedValue(receipt)
})
async function setup(signedIn = true) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (signedIn) session.user = { ...user }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/test/:id', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>其他页</p>' } },
    ],
  })
  await router.push('/test/11')
  await router.isReady()
  const w = mount(Page, { global: { plugins: [pinia, router] } })
  await flushPromises()
  return { w, session, router }
}
type Wrapper = Awaited<ReturnType<typeof setup>>['w']
async function consent(w: Wrapper) {
  await w.get('textarea').setValue('核对合成新版')
  for (const box of w.findAll('[type=checkbox]')) await box.setValue(true)
}
async function submit(w: Wrapper) {
  await w.get('form').trigger('submit')
  await flushPromises()
}
async function refresh(w: Wrapper) {
  await w
    .findAll('button')
    .find((b) => b.text() === '重新预检来源')!
    .trigger('click')
  await flushPromises()
}
const fail = (status: number) => new ApiError(status, { code: 'TEST', message: '合成失败' })
function pending<T>() {
  let resolve!: (v: T) => void
  const promise = new Promise<T>((r) => {
    resolve = r
  })
  return { promise, resolve }
}

it('does not fetch or show private context for a guest', async () => {
  const { w } = await setup(false)
  expect(migrationApi.context).not.toHaveBeenCalled()
  expect(w.text()).toContain('登录后继续')
  w.unmount()
})
it('shows new eligibility as text, keeps both source identities, and requires two explicit confirmations', async () => {
  const { w } = await setup()
  expect(w.text()).toContain('建队时来源')
  expect(w.text()).toContain('#31')
  expect(w.text()).toContain('#32')
  expect(w.find('img').exists()).toBe(false)
  expect(w.text()).toContain('<img src=x onerror=alert(1)>')
  await w.get('textarea').setValue('核对合成新版')
  await submit(w)
  expect(migrationApi.migrate).not.toHaveBeenCalled()
  await w.findAll('[type=checkbox]')[0]!.setValue(true)
  await submit(w)
  expect(migrationApi.migrate).not.toHaveBeenCalled()
  await w.findAll('[type=checkbox]')[1]!.setValue(true)
  vi.mocked(migrationApi.context).mockResolvedValue(migrated())
  await submit(w)
  expect(migrationApi.migrate).toHaveBeenCalledWith(
    '11',
    {
      expectedVersion: 4,
      expectedBoundRevisionId: 31,
      targetCompetitionRevisionId: 32,
      reason: '核对合成新版',
      confirmed: true,
      eligibilityAcknowledged: true,
    },
    expect.any(String),
  )
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).toContain('迁移已保存')
  expect(w.find('a[href="/account/teams/11/recruitment"]').exists()).toBe(true)
  w.unmount()
})
it('resets both confirmations when the reason changes', async () => {
  const { w } = await setup()
  await consent(w)
  await w.get('textarea').setValue('另一个原因')
  await submit(w)
  expect(migrationApi.migrate).not.toHaveBeenCalled()
  w.unmount()
})
it('shows pending-review and member-limit conflicts and offers the original withdrawal path', async () => {
  const c = structuredClone(context)
  c.preview.blockers = ['PENDING_RECRUITMENT_REVIEW', 'MEMBERS_EXCEED_LIMIT']
  c.preview.automaticChecksPassed = false
  vi.mocked(migrationApi.context).mockResolvedValue(c)
  const { w } = await setup()
  expect(w.text()).toContain('先到提交记录撤回')
  expect(w.text()).toContain('不会自动移除成员')
  expect(w.find('form').exists()).toBe(false)
  expect(w.find('a[href="/account/teams/11/submissions"]').exists()).toBe(true)
  w.unmount()
})
it('permits known draft repairs for closed recruitment without implying reopening', async () => {
  const c = structuredClone(context)
  c.team.recruitmentStatus = 'CLOSED'
  c.preview.draftAdjustments = ['CAPACITY_ADJUSTMENT_REQUIRED', 'DEADLINE_ADJUSTMENT_REQUIRED']
  vi.mocked(migrationApi.context).mockResolvedValue(c)
  const { w } = await setup()
  expect(w.text()).toContain('不会自动修改时间')
  expect(w.text()).toContain('不会将其重开')
  expect(w.find('form').exists()).toBe(true)
  w.unmount()
})
it('does not show an executable form for cross-read version mismatch or missing public details', async () => {
  const c = structuredClone(context)
  c.preview.teamVersion++
  c.source = null
  c.sourceError = '合成读取失败'
  vi.mocked(migrationApi.context).mockResolvedValue(c)
  const { w } = await setup()
  expect(w.text()).toContain('版本不一致')
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it('does not show old data while a refresh is loading', async () => {
  const { w } = await setup()
  const read = pending<MigrationContext>()
  vi.mocked(migrationApi.context).mockReturnValueOnce(read.promise)
  await w
    .findAll('button')
    .find((b) => b.text() === '重新预检来源')!
    .trigger('click')
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
  read.resolve(context)
  await flushPromises()
  w.unmount()
})
it.each([401, 403, 404])('clears private content after read denial %i', async (code) => {
  const { w } = await setup()
  await consent(w)
  vi.mocked(migrationApi.context).mockRejectedValue(fail(code))
  await refresh(w)
  expect(w.text()).not.toContain(context.team.name)
  expect(w.find('textarea').exists()).toBe(false)
  w.unmount()
})
it.each([401, 403, 404])('clears private content after write denial %i', async (code) => {
  const { w } = await setup()
  await consent(w)
  vi.mocked(migrationApi.migrate).mockRejectedValue(fail(code))
  await submit(w)
  expect(w.text()).not.toContain(context.team.name)
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it('requires a successful fresh preview and two new confirmations after a conflict', async () => {
  const { w } = await setup()
  await consent(w)
  vi.mocked(migrationApi.migrate).mockRejectedValueOnce(fail(409))
  await submit(w)
  await submit(w)
  expect(migrationApi.migrate).toHaveBeenCalledTimes(1)
  await refresh(w)
  await submit(w)
  expect(migrationApi.migrate).toHaveBeenCalledTimes(1)
  await consent(w)
  vi.mocked(migrationApi.context).mockResolvedValue(migrated())
  await submit(w)
  expect(migrationApi.migrate).toHaveBeenCalledTimes(2)
  w.unmount()
})
it('freezes an uncertain command and retries exactly the same body and key', async () => {
  const { w } = await setup()
  await consent(w)
  vi.mocked(migrationApi.migrate).mockRejectedValueOnce(new Error('断开'))
  await submit(w)
  const first = vi.mocked(migrationApi.migrate).mock.calls[0]!
  expect(w.get('fieldset').attributes('disabled')).toBeDefined()
  expect(w.text()).toContain('按原内容重试迁移')
  vi.mocked(migrationApi.context).mockResolvedValue(migrated())
  await submit(w)
  expect(vi.mocked(migrationApi.migrate).mock.calls[1]).toEqual(first)
  w.unmount()
})
it('does not fabricate a receipt when an uncertain command is followed by a changed read', async () => {
  const { w } = await setup()
  await consent(w)
  vi.mocked(migrationApi.migrate).mockRejectedValueOnce(fail(500))
  await submit(w)
  vi.mocked(migrationApi.context).mockResolvedValue(migrated())
  await refresh(w)
  expect(w.text()).toContain('未取得回执')
  expect(w.find('.el-alert--success').exists()).toBe(false)
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})
it('locks a saved write even if its follow-up read fails, until separate navigation', async () => {
  const { w } = await setup()
  await consent(w)
  vi.mocked(migrationApi.context).mockRejectedValueOnce(fail(500))
  await submit(w)
  expect(w.text()).toContain('迁移已保存，但最新状态尚未读取')
  vi.mocked(migrationApi.context).mockResolvedValue(context)
  await refresh(w)
  expect(w.find('form').exists()).toBe(false)
  expect(migrationApi.migrate).toHaveBeenCalledTimes(1)
  w.unmount()
})
it('blocks rapid duplicate submits while the command is in flight', async () => {
  const { w } = await setup()
  const write = pending<MigrationReceipt>()
  vi.mocked(migrationApi.migrate).mockReturnValue(write.promise)
  await consent(w)
  await w.get('form').trigger('submit')
  await w.get('form').trigger('submit')
  expect(migrationApi.migrate).toHaveBeenCalledTimes(1)
  vi.mocked(migrationApi.context).mockResolvedValue(migrated())
  write.resolve(receipt)
  await flushPromises()
  w.unmount()
})
it.each(['route', 'user', 'generation', 'unmount'])(
  'ignores a late success after %s changes',
  async (change) => {
    const { w, router, session } = await setup()
    const write = pending<MigrationReceipt>()
    vi.mocked(migrationApi.migrate).mockReturnValueOnce(write.promise)
    await consent(w)
    await w.get('form').trigger('submit')
    const reads = vi.mocked(migrationApi.context).mock.calls.length
    if (change === 'route') await router.push('/test/12')
    if (change === 'user') session.user = { ...user, id: '2' }
    if (change === 'generation') session.authGeneration++
    if (change === 'unmount') w.unmount()
    await flushPromises()
    const afterChange = vi.mocked(migrationApi.context).mock.calls.length
    write.resolve(receipt)
    await flushPromises()
    expect(vi.mocked(migrationApi.context).mock.calls.length).toBe(afterChange)
    expect(afterChange).toBeGreaterThanOrEqual(reads)
    if (change !== 'unmount') {
      expect(w.text()).not.toContain('迁移已保存')
      w.unmount()
    }
  },
)
