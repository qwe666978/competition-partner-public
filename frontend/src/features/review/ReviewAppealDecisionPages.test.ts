import { beforeEach, afterEach, it, expect, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { ApiError } from '../../api/http'
import { useSessionStore } from '../../stores/session'
import Form from './ReviewAppealDecisionPage.vue'
import Result from './ReviewAppealResultPage.vue'
import { appealAccessApi } from './appeal-access-api'
import {
  appealDecisionApi as api,
  decisionPolicy,
  type PartyDecision,
  type DecisionReceipt,
} from './appeal-decision-api'
vi.mock('./appeal-access-api', () => ({ appealAccessApi: { detail: vi.fn() } }))
vi.mock('./appeal-decision-api', async (original) => ({
  ...(await original<typeof import('./appeal-decision-api')>()),
  appealDecisionApi: { decide: vi.fn(), received: vi.fn(), authored: vi.fn() },
}))
const id = 'a2700cb0-195d-42e8-869a-b47efc89e797',
  at = '2026-11-30T02:00:00Z'
const result = (): PartyDecision => ({
  outcome: 'KEEP_RULES',
  explanation: '<script>双方合成说明</script>',
  decidedAt: at,
})
const receipt = (): DecisionReceipt => ({
  id,
  policyVersion: decisionPolicy,
  outcome: 'KEEP_RULES',
  decidedAt: at,
})
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(appealAccessApi.detail).mockResolvedValue({
    task: { id, submittedAt: at, state: 'CLAIMED' },
    reason: '私有理由绝不自动复制',
  } as Awaited<ReturnType<typeof appealAccessApi.detail>>)
  vi.mocked(api.decide).mockResolvedValue(receipt())
  vi.mocked(api.received).mockResolvedValue(result())
  vi.mocked(api.authored).mockResolvedValue(result())
})
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))
async function setup(mode: 'form' | 'received' | 'authored' = 'form', role = 'MODERATOR') {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (role !== 'GUEST')
    session.user = {
      id: '1',
      email: 'synthetic@example.test',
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
      roles: [role],
    }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/tasks/:id', component: Form },
      { path: '/result/:id/:target', component: Result, props: { asAuthor: mode === 'authored' } },
      { path: '/:pathMatch(.*)*', component: { template: '<p>test</p>' } },
    ],
  })
  await router.push(mode === 'form' ? '/tasks/' + id : '/result/11/2')
  const w = mount({ template: '<RouterView />' }, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, router, session }
}
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
async function ready(w: VueWrapper) {
  await w.get('select').setValue('KEEP_RULES')
  await w.get('textarea').setValue(' 独立双方说明\n ')
  await w.get('input[type=checkbox]').setValue(true)
}
it('starts empty/unconfirmed and never prepopulates or renders private appeal text', async () => {
  const { w } = await setup()
  expect(w.get('textarea').element).toHaveProperty('value', '')
  expect(w.get('select').element).toHaveProperty('value', '')
  expect(w.text()).not.toContain('私有理由绝不自动复制')
  await w.get('form').trigger('submit')
  expect(api.decide).not.toHaveBeenCalled()
})
it('submits explicit exact body then hides form and retains only receipt', async () => {
  const { w } = await setup()
  await ready(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(api.decide).toHaveBeenCalledWith(
    id,
    {
      policyVersion: decisionPolicy,
      outcome: 'KEEP_RULES',
      explanation: ' 独立双方说明\n ',
      confirmed: true,
    },
    expect.any(String),
  )
  expect(w.text()).toContain('结案回执已确认')
  expect(w.find('form').exists()).toBe(false)
  expect(appealAccessApi.detail).toHaveBeenCalledTimes(1)
})
it('unknown outcome freezes body and retries exact original command', async () => {
  vi.mocked(api.decide).mockRejectedValueOnce(new ApiError(0, { code: 'NETWORK', message: '断网' }))
  const { w } = await setup()
  await ready(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  const first = vi.mocked(api.decide).mock.calls[0]
  expect(w.get('fieldset').element).toHaveProperty('disabled', true)
  await button(w, '重试原请求').trigger('click')
  await flushPromises()
  expect(vi.mocked(api.decide).mock.calls[1]).toEqual(first)
})
it('editing resets confirmation and oversized notes cannot submit', async () => {
  const { w } = await setup()
  await ready(w)
  await w.get('textarea').setValue('修改')
  expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', false)
  await w.get('textarea').setValue('😀'.repeat(1001))
  await w.get('form').trigger('submit')
  expect(api.decide).not.toHaveBeenCalled()
})
it.each([409, 429])(
  'known rejection %s retains explanation but requires reread',
  async (status) => {
    vi.mocked(api.decide).mockRejectedValue(
      new ApiError(status, { code: 'CLOSED', message: '请核对' }),
    )
    const { w } = await setup()
    await ready(w)
    await w.get('form').trigger('submit')
    await flushPromises()
    expect(w.get('textarea').element).toHaveProperty('value', ' 独立双方说明\n ')
    expect(w.get('fieldset').element).toHaveProperty('disabled', true)
    expect(api.decide).toHaveBeenCalledTimes(1)
  },
)
it.each([401, 403, 404])('permission rejection %s clears submission form', async (status) => {
  vi.mocked(api.decide).mockRejectedValue(
    new ApiError(status, { code: 'DENIED', message: '无权限' }),
  )
  const { w } = await setup()
  await ready(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
})
it('dirty reread confirms discard and hides closed task after server denial', async () => {
  const { w } = await setup()
  await ready(w)
  await button(w, '重新核对结案权限').trigger('click')
  expect(appealAccessApi.detail).toHaveBeenCalledTimes(1)
  vi.mocked(appealAccessApi.detail).mockRejectedValue(
    new ApiError(404, { code: 'CLOSED', message: '不可访问' }),
  )
  await button(w, '确认放弃并重新读取').trigger('click')
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
})
it.each(['GUEST', 'USER'])('non-reviewer %s never loads task or submits', async (role) => {
  const { w } = await setup('form', role)
  expect(appealAccessApi.detail).not.toHaveBeenCalled()
  expect(w.find('form').exists()).toBe(false)
})
it('logout ignores a late receipt and wipes editor', async () => {
  let finish!: (v: DecisionReceipt) => void
  vi.mocked(api.decide).mockReturnValue(
    new Promise((r) => {
      finish = r
    }),
  )
  const { w, session } = await setup()
  await ready(w)
  await w.get('form').trigger('submit')
  session.user = null
  await flushPromises()
  finish(receipt())
  await flushPromises()
  expect(w.text()).not.toContain('结案回执已确认')
  expect(w.find('textarea').exists()).toBe(false)
})
it.each(['received', 'authored'] as const)(
  'queries only its own %s direction and escapes shared note',
  async (mode) => {
    const { w } = await setup(mode, 'USER')
    expect(mode === 'received' ? api.received : api.authored).toHaveBeenCalledWith('11', '2')
    expect(mode === 'received' ? api.authored : api.received).not.toHaveBeenCalled()
    expect(appealAccessApi.detail).not.toHaveBeenCalled()
    expect(w.text()).toContain('<script>双方合成说明</script>')
    expect(w.find('script').exists()).toBe(false)
    expect(w.find('form').exists()).toBe(false)
  },
)
it('unavailable result does not claim there is no pending appeal', async () => {
  vi.mocked(api.received).mockRejectedValue(
    new ApiError(404, { code: 'UNAVAILABLE', message: '无可访问结果' }),
  )
  const { w } = await setup('received', 'USER')
  expect(w.text()).toContain('未找到可访问的资料')
  expect(w.text()).not.toContain('当前没有申诉')
})
it('failed result reread hides old shared explanation', async () => {
  const { w } = await setup('received', 'USER')
  vi.mocked(api.received).mockRejectedValue(
    new ApiError(500, { code: 'FAILED', message: '读取失败' }),
  )
  await button(w, '重新读取处理结果').trigger('click')
  await flushPromises()
  expect(w.text()).not.toContain('<script>双方合成说明</script>')
})
it('target switch ignores late original party result', async () => {
  let finish!: (v: PartyDecision) => void
  vi.mocked(api.received)
    .mockReturnValueOnce(
      new Promise((r) => {
        finish = r
      }),
    )
    .mockRejectedValueOnce(new ApiError(404, { code: 'UNAVAILABLE', message: '不可访问' }))
  const { w, router } = await setup('received', 'USER')
  await router.push('/result/11/3')
  await flushPromises()
  finish(result())
  await flushPromises()
  expect(w.text()).not.toContain('<script>双方合成说明</script>')
})
