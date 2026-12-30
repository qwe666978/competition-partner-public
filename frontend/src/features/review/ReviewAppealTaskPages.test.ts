import { beforeEach, afterEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { ApiError } from '../../api/http'
import { useSessionStore } from '../../stores/session'
import Queue from './ReviewAppealTaskQueuePage.vue'
import Detail from './ReviewAppealTaskDetailPage.vue'
import { appealAccessApi as api, accessNotice, type TaskDetail } from './appeal-access-api'
vi.mock('./appeal-access-api', async (original) => ({
  ...(await original<typeof import('./appeal-access-api')>()),
  appealAccessApi: { queue: vi.fn(), claim: vi.fn(), detail: vi.fn() },
}))
const id = 'a2700cb0-195d-42e8-869a-b47efc89e797',
  other = '00000000-0000-0000-0000-000000000000',
  at = '2026-11-29T20:00:00Z'
const task = { id, submittedAt: at, state: 'UNCLAIMED' as const }
const detail = (): TaskDetail => ({
  task: { ...task, state: 'CLAIMED' },
  reason: '<script>私有合成理由</script>',
  scores: { completion: 1, communication: 2, punctuality: 3, collaboration: 4, responsibility: 5 },
  memberFacts: {
    policyVersion: 'P10_V1',
    sameTeamHistoryRecorded: true,
    minimumOverlapSatisfied: true,
  },
  notice: accessNotice,
})
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(api.queue).mockResolvedValue({ items: [task], total: 1, page: 1, size: 20 })
  vi.mocked(api.claim).mockResolvedValue({ id, state: 'CLAIMED', claimedAt: at })
  vi.mocked(api.detail).mockResolvedValue(detail())
})
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))
async function setup(mode: 'queue' | 'detail' = 'queue', role = 'MODERATOR') {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (role !== 'GUEST')
    session.user = {
      id: '1',
      email: 'synthetic@example.test',
      nickname: '合成审核员',
      school: null,
      major: null,
      cityCode: null,
      bio: null,
      background: null,
      visibility: 'PRIVATE',
      discoverable: false,
      version: 0,
      emailVerified: false,
      roles: [role],
    }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/tasks', component: Queue },
      { path: '/tasks/:id', component: Detail },
      { path: '/:pathMatch(.*)*', component: { template: '<p>test</p>' } },
    ],
  })
  await router.push(mode === 'queue' ? '/tasks' : `/tasks/${id}`)
  const w = mount({ template: '<RouterView />' }, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, router, session }
}
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
async function ready(w: VueWrapper) {
  await w.get('input[type=radio]').setValue()
  await w.get('input[type=checkbox]').setValue(true)
}
it('requires chosen task and explicit confirmation and does not auto-read detail', async () => {
  const { w } = await setup()
  await button(w, '领取申诉审核任务').trigger('click')
  expect(api.claim).not.toHaveBeenCalled()
  expect(api.detail).not.toHaveBeenCalled()
  expect(w.text()).not.toContain('私有合成理由')
})
it('claims once with key and requires explicit task opening', async () => {
  const { w } = await setup()
  await ready(w)
  await button(w, '领取申诉审核任务').trigger('click')
  await flushPromises()
  expect(api.claim).toHaveBeenCalledWith(id, expect.any(String))
  expect(api.detail).not.toHaveBeenCalled()
  expect(w.text()).toContain('领取回执已确认')
  expect(w.text()).toContain('打开本次领取任务')
})
it('unknown claim outcome freezes selection and retries original key', async () => {
  vi.mocked(api.claim).mockRejectedValueOnce(new ApiError(0, { code: 'NETWORK', message: '断网' }))
  const { w } = await setup()
  await ready(w)
  await button(w, '领取申诉审核任务').trigger('click')
  await flushPromises()
  const first = vi.mocked(api.claim).mock.calls[0]
  expect(w.get('input[type=radio]').element).toHaveProperty('disabled', true)
  await button(w, '重试原请求').trigger('click')
  await flushPromises()
  expect(vi.mocked(api.claim).mock.calls[1]).toEqual(first)
})
it.each([409, 429])('claim failure %s requires reread, never automatic retry', async (status) => {
  vi.mocked(api.claim).mockRejectedValue(
    new ApiError(status, { code: 'REJECTED', message: '状态已变' }),
  )
  const { w } = await setup()
  await ready(w)
  await button(w, '领取申诉审核任务').trigger('click')
  await flushPromises()
  expect(api.claim).toHaveBeenCalledTimes(1)
  expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', false)
})
it('changing scope resets selection and binds MINE read', async () => {
  const { w } = await setup()
  await ready(w)
  vi.mocked(api.queue).mockResolvedValue({ items: [], total: 0, page: 1, size: 20 })
  await w.get('select').setValue('MINE')
  await flushPromises()
  expect(api.queue).toHaveBeenLastCalledWith('MINE', 1)
  expect(w.text()).toContain('暂无可访问任务')
  expect(w.find('input[type=checkbox]').exists()).toBe(false)
})
it('dirty reread explicitly discards choice', async () => {
  const { w } = await setup()
  await ready(w)
  await button(w, '重新读取任务').trigger('click')
  expect(api.queue).toHaveBeenCalledTimes(1)
  await button(w, '确认放弃并重新读取').trigger('click')
  await flushPromises()
  expect(w.get('input[type=radio]').element).toHaveProperty('checked', false)
})
it('detail projects only scores and text, with no decision or file controls', async () => {
  const { w } = await setup('detail')
  expect(w.text()).toContain('<script>私有合成理由</script>')
  expect(w.find('script').exists()).toBe(false)
  expect(w.findAll('dd').map((x) => x.text())).toEqual(['1 分', '2 分', '3 分', '4 分', '5 分'])
  expect(w.find('form').exists()).toBe(false)
})
it.each(['queue', 'detail'] as const)(
  'guest and ordinary user never request private %s',
  async (mode) => {
    await setup(mode, 'GUEST')
    await setup(mode, 'USER')
    expect(api.queue).not.toHaveBeenCalled()
    expect(api.detail).not.toHaveBeenCalled()
  },
)
it('reread after revoked access hides old reason and scores', async () => {
  const { w } = await setup('detail')
  vi.mocked(api.detail).mockRejectedValue(
    new ApiError(404, { code: 'UNAVAILABLE', message: '无权读取' }),
  )
  await button(w, '重新核对访问权限').trigger('click')
  await flushPromises()
  expect(w.text()).not.toContain('私有合成理由')
  expect(w.findAll('dd')).toHaveLength(0)
  expect(w.text()).toContain('未找到可访问的资料')
})
it('logout ignores late private task content', async () => {
  let finish!: (v: TaskDetail) => void
  vi.mocked(api.detail).mockReturnValue(
    new Promise((r) => {
      finish = r
    }),
  )
  const { w, session } = await setup('detail')
  session.user = null
  await flushPromises()
  finish(detail())
  await flushPromises()
  expect(w.text()).not.toContain('私有合成理由')
})
it('target change ignores late original details', async () => {
  let finish!: (v: TaskDetail) => void
  vi.mocked(api.detail)
    .mockReturnValueOnce(
      new Promise((r) => {
        finish = r
      }),
    )
    .mockRejectedValueOnce(new ApiError(404, { code: 'UNAVAILABLE', message: '无权读取' }))
  const { w, router } = await setup('detail')
  await router.push('/tasks/' + other)
  await flushPromises()
  finish(detail())
  await flushPromises()
  expect(w.text()).not.toContain('私有合成理由')
})
it('logout ignores a late claim receipt', async () => {
  let finish!: (v: { id: string; state: 'CLAIMED'; claimedAt: string }) => void
  vi.mocked(api.claim).mockReturnValue(
    new Promise((r) => {
      finish = r
    }),
  )
  const { w, session } = await setup()
  await ready(w)
  await button(w, '领取申诉审核任务').trigger('click')
  session.user = null
  await flushPromises()
  finish({ id, state: 'CLAIMED', claimedAt: at })
  await flushPromises()
  expect(w.text()).not.toContain('领取回执已确认')
})
