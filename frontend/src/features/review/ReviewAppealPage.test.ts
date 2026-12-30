import { beforeEach, afterEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { ApiError } from '../../api/http'
import { useSessionStore } from '../../stores/session'
import Page from './ReviewAppealPage.vue'
import { appealApi, appealPolicy, appealWindowPolicy, type AppealWindow } from './appeal-api'
vi.mock('./appeal-api', async (original) => ({
  ...(await original<typeof import('./appeal-api')>()),
  appealApi: { window: vi.fn(), read: vi.fn(), submit: vi.fn() },
}))
const period = (): AppealWindow => ({
  state: 'PERIOD_OPEN',
  policyVersion: appealWindowPolicy,
  firstDisplayedAt: '2026-11-01T00:00:00Z',
  closesAt: '2026-11-15T00:00:00Z',
  submissionAvailable: true,
})
const receipt = () => ({
  id: 'a2700cb0-195d-42e8-869a-b47efc89e797',
  policyVersion: appealPolicy,
  state: 'SUBMITTED' as const,
  submittedAt: '2026-11-02T00:00:00Z',
})
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(appealApi.window).mockResolvedValue(period())
  vi.mocked(appealApi.read).mockRejectedValue(
    new ApiError(404, { code: 'NOT_FOUND', message: '无可访问记录' }),
  )
  vi.mocked(appealApi.submit).mockResolvedValue(receipt())
})
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))
async function setup(signedIn = true) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (signedIn)
    session.user = {
      id: '1',
      email: 'synthetic@example.test',
      nickname: '合成',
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
      { path: '/appeal/:id/:target', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>test</p>' } },
    ],
  })
  await router.push('/appeal/11/2')
  const w = mount({ template: '<RouterView />' }, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, router, session }
}
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
async function ready(w: VueWrapper) {
  await w.get('textarea').setValue(' 合成私有理由\n ')
  await w.get('input[type=checkbox]').setValue(true)
}
it('starts blank/unconfirmed and does not submit on forged submit', async () => {
  const { w } = await setup()
  expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', false)
  expect(w.get('textarea').element).toHaveProperty('value', '')
  await w.get('form').trigger('submit')
  expect(appealApi.submit).not.toHaveBeenCalled()
  expect(w.text()).toContain('本页不会读取五维或启动计时')
})
it('submits exact reason, direction and confirmation and reads saved result explicitly', async () => {
  const { w } = await setup()
  await ready(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(appealApi.submit).toHaveBeenCalledWith(
    '11',
    '2',
    { policyVersion: appealPolicy, confirmed: true, reason: ' 合成私有理由\n ' },
    expect.any(String),
  )
  expect(w.text()).toContain('申诉提交回执已确认')
  expect(w.find('form').exists()).toBe(false)
  vi.mocked(appealApi.read).mockResolvedValue({ ...receipt(), reason: '已保存原文' })
  await button(w, '重新读取申诉资料').trigger('click')
  await flushPromises()
  expect(w.text()).toContain('已保存原文')
})
it('editing reason clears confirmation and oversized/blank reasons do not submit', async () => {
  const { w } = await setup()
  await ready(w)
  await w.get('textarea').setValue('修改')
  expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', false)
  await w.get('textarea').setValue('😀'.repeat(2001))
  await w.get('form').trigger('submit')
  expect(appealApi.submit).not.toHaveBeenCalled()
})
it('unknown outcome freezes reason and replays exact key and body', async () => {
  vi.mocked(appealApi.submit).mockRejectedValueOnce(
    new ApiError(0, { code: 'NETWORK', message: '断网' }),
  )
  const { w } = await setup()
  await ready(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  const first = vi.mocked(appealApi.submit).mock.calls[0]
  expect(w.get('fieldset').element).toHaveProperty('disabled', true)
  await button(w, '重试原请求').trigger('click')
  await flushPromises()
  expect(vi.mocked(appealApi.submit).mock.calls[1]).toEqual(first)
})
it.each([400, 409, 429])(
  'known rejection %s keeps input, clears confirmation and never auto-retries',
  async (code) => {
    vi.mocked(appealApi.submit).mockRejectedValue(
      new ApiError(code, { code: 'REJECTED', message: '请核对' }),
    )
    const { w } = await setup()
    await ready(w)
    await w.get('form').trigger('submit')
    await flushPromises()
    expect(w.get('textarea').element).toHaveProperty('value', ' 合成私有理由\n ')
    expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', false)
    expect(appealApi.submit).toHaveBeenCalledTimes(1)
  },
)
it.each(['NOT_RECORDED', 'NOT_YET_OPEN', 'PERIOD_CLOSED'] as const)(
  'does not offer form for %s',
  async (state) => {
    vi.mocked(appealApi.window).mockResolvedValue({
      ...period(),
      state,
      submissionAvailable: false,
    })
    const { w } = await setup()
    expect(w.find('form').exists()).toBe(false)
  },
)
it('feature unavailable does not claim an appeal was absent', async () => {
  vi.mocked(appealApi.window).mockRejectedValue(
    new ApiError(404, { code: 'NOT_FOUND', message: '不可用' }),
  )
  const { w } = await setup()
  expect(w.text()).toContain('未找到可访问的资料')
  expect(w.find('form').exists()).toBe(false)
  expect(appealApi.read).not.toHaveBeenCalled()
})
it('saved reason renders text and no edit or withdraw', async () => {
  vi.mocked(appealApi.read).mockResolvedValue({ ...receipt(), reason: '<script>私有理由</script>' })
  const { w } = await setup()
  expect(w.text()).toContain('<script>私有理由</script>')
  expect(w.find('script').exists()).toBe(false)
  expect(w.find('form').exists()).toBe(false)
})
it('guest never queries private data', async () => {
  const { w } = await setup(false)
  expect(w.text()).toContain('登录后继续')
  expect(appealApi.window).not.toHaveBeenCalled()
  expect(appealApi.read).not.toHaveBeenCalled()
})
it.each([401, 403])('permission loss %s hides form and stale data', async (code) => {
  vi.mocked(appealApi.submit).mockRejectedValue(
    new ApiError(code, { code: 'DENIED', message: '拒绝' }),
  )
  const { w } = await setup()
  await ready(w)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('本次读取的申诉资料')
})
it('dirty reload requires discard confirmation', async () => {
  const { w } = await setup()
  await ready(w)
  await button(w, '重新读取申诉资料').trigger('click')
  expect(appealApi.window).toHaveBeenCalledTimes(1)
  await button(w, '确认放弃并重新读取').trigger('click')
  await flushPromises()
  expect(w.get('textarea').element).toHaveProperty('value', '')
})
it('reread failure hides saved reason until retry', async () => {
  vi.mocked(appealApi.read).mockResolvedValue({ ...receipt(), reason: '旧私有理由' })
  const { w } = await setup()
  vi.mocked(appealApi.window).mockRejectedValueOnce(
    new ApiError(500, { code: 'FAIL', message: '失败' }),
  )
  await button(w, '重新读取申诉资料').trigger('click')
  await flushPromises()
  expect(w.text()).not.toContain('旧私有理由')
  await button(w, '重新加载').trigger('click')
  await flushPromises()
  expect(w.text()).toContain('旧私有理由')
})
it('route change discards inputs and ignores late old receipt', async () => {
  let finish!: (v: ReturnType<typeof receipt>) => void
  vi.mocked(appealApi.submit).mockReturnValue(
    new Promise((r) => {
      finish = r
    }),
  )
  const { w, router } = await setup()
  await ready(w)
  await w.get('form').trigger('submit')
  await router.push('/appeal/11/3')
  await flushPromises()
  finish(receipt())
  await flushPromises()
  expect(w.text()).not.toContain('申诉提交回执已确认')
  expect(appealApi.window).toHaveBeenLastCalledWith('11', '3')
})
it('logout ignores pending own data', async () => {
  let finish!: (v: ReturnType<typeof receipt> & { reason: string }) => void
  vi.mocked(appealApi.read).mockReturnValue(
    new Promise((r) => {
      finish = r
    }),
  )
  const { w, session } = await setup()
  session.user = null
  await flushPromises()
  finish({ ...receipt(), reason: '不应显示' })
  await flushPromises()
  expect(w.text()).not.toContain('不应显示')
  expect(w.text()).toContain('登录后继续')
})
it('open dates without server capability do not offer submission', async () => {
  vi.mocked(appealApi.window).mockResolvedValue({ ...period(), submissionAvailable: false })
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(false)
})
it('loading and late old own reason are isolated on target change', async () => {
  let finish!: (v: ReturnType<typeof receipt> & { reason: string }) => void
  vi.mocked(appealApi.read).mockReturnValueOnce(
    new Promise((r) => {
      finish = r
    }),
  )
  const { w, router } = await setup()
  expect(w.find('[aria-label="正在读取资料"]').exists()).toBe(true)
  await router.push('/appeal/11/3')
  await flushPromises()
  finish({ ...receipt(), reason: '原对象私有理由' })
  await flushPromises()
  expect(w.text()).not.toContain('原对象私有理由')
})
