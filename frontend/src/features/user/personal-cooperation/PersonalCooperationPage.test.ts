import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { personalCooperationApi } from './api'
import { toChoice, type CooperationPreference } from './model'
const empty: CooperationPreference = {
  version: 0,
  mode: 'UNKNOWN',
  useForMatching: false,
  displaySummary: false,
}
import Page from './PersonalCooperationPage.vue'
vi.mock('./api', () => ({ personalCooperationApi: { read: vi.fn(), save: vi.fn() } }))
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(personalCooperationApi.read).mockResolvedValue({ ...empty })
  vi.mocked(personalCooperationApi.save).mockImplementation(async (body) => ({
    version: body.expectedVersion + 1,
    ...toChoice(body),
  }))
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
      email: 'synthetic-cooperation@example.test',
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
      { path: '/account/personal-cooperation', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>测试页面</p>' } },
    ],
  })
  await router.push('/account/personal-cooperation')
  const w = mount(Page, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session, router }
}

const button = (w: VueWrapper, name = '保存个人合作方式') =>
  w.findAll('button').find((b) => b.text() === name)!
const confirm = (w: VueWrapper) => w.get('#personal-cooperation-confirm')
async function choose(w: VueWrapper) {
  await w.get('#personal-cooperation-mode').setValue('BOTH_ACCEPTED')
  await confirm(w).setValue(true)
}
async function submit(w: VueWrapper) {
  await w.get('form').trigger('submit')
  await flushPromises()
}
function deferred<T>() {
  let resolve!: (v: T) => void, reject!: (v: unknown) => void
  const promise = new Promise<T>((yes, no) => {
    resolve = yes
    reject = no
  })
  return { promise, resolve, reject }
}
it('guest does not read private preference', async () => {
  const { w } = await setup(false)
  expect(personalCooperationApi.read).not.toHaveBeenCalled()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).toContain('登录后继续')
})
it('loading never invents unknown/default state or editable form', async () => {
  const pending = deferred<CooperationPreference>()
  vi.mocked(personalCooperationApi.read).mockReturnValueOnce(pending.promise)
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('已保存选择')
  pending.resolve(empty)
  await flushPromises()
  expect(w.text()).toContain('已保存选择：未填写')
})
it('explicit default is off, four modes and no automatic write', async () => {
  const { w } = await setup()
  expect(w.get('#personal-cooperation-mode').element).toHaveProperty('value', 'UNKNOWN')
  expect(w.findAll('input:checked')).toHaveLength(0)
  expect(w.findAll('option')).toHaveLength(4)
  await submit(w)
  expect(personalCooperationApi.save).not.toHaveBeenCalled()
  expect(w.text()).toContain('关闭授权后保留你的填写')
})
it('edits need confirmation again, display/use contradiction is not silently fixed', async () => {
  const { w } = await setup()
  await choose(w)
  await w.get('#personal-cooperation-display').setValue(true)
  expect(confirm(w).element).toHaveProperty('checked', false)
  expect(w.get('#personal-cooperation-use').element).toHaveProperty('checked', false)
  await submit(w)
  expect(personalCooperationApi.save).not.toHaveBeenCalled()
  expect(w.text()).toContain('摘要展示尚未允许匹配使用')
  await w.get('#personal-cooperation-use').setValue(true)
  await confirm(w).setValue(true)
  await submit(w)
  expect(personalCooperationApi.save).toHaveBeenCalledExactlyOnceWith({
    expectedVersion: 0,
    mode: 'BOTH_ACCEPTED',
    useForMatching: true,
    displaySummary: true,
  })
})
it('successful exact response updates saved choice only; revocation preserves mode and uses next version', async () => {
  const { w, session } = await setup()
  const original = JSON.stringify(session.user)
  await choose(w)
  await w.get('#personal-cooperation-use').setValue(true)
  await w.get('#personal-cooperation-display').setValue(true)
  await confirm(w).setValue(true)
  await submit(w)
  expect(w.text()).toContain('个人合作方式与授权已保存')
  expect(w.text()).toContain('已保存选择：线上线下都接受')
  expect(JSON.stringify(session.user)).toBe(original)
  await w.get('#personal-cooperation-display').setValue(false)
  await w.get('#personal-cooperation-use').setValue(false)
  await confirm(w).setValue(true)
  await submit(w)
  expect(personalCooperationApi.save).toHaveBeenLastCalledWith({
    expectedVersion: 1,
    mode: 'BOTH_ACCEPTED',
    useForMatching: false,
    displaySummary: false,
  })
  expect(w.get('#personal-cooperation-mode').element).toHaveProperty('value', 'BOTH_ACCEPTED')
})
it.each([409, 429, 0, 500, 502])(
  '%i preserves choice, blocks repeat and requires explicit read/discard',
  async (code) => {
    vi.mocked(personalCooperationApi.save).mockRejectedValueOnce(
      new ApiError(code, { code: 'TEST', message: '受控失败' }),
    )
    const { w } = await setup()
    await choose(w)
    await submit(w)
    expect(w.get('#personal-cooperation-mode').element).toHaveProperty('value', 'BOTH_ACCEPTED')
    await submit(w)
    expect(personalCooperationApi.save).toHaveBeenCalledTimes(1)
    await button(w, '读取服务器状态').trigger('click')
    expect(personalCooperationApi.read).toHaveBeenCalledTimes(1)
    await button(w, '保留本页选择').trigger('click')
    await button(w, '读取服务器状态').trigger('click')
    await button(w, '确认放弃并重新读取').trigger('click')
    await flushPromises()
    expect(w.get('#personal-cooperation-mode').element).toHaveProperty('value', 'UNKNOWN')
    expect(confirm(w).element).toHaveProperty('checked', false)
    if ([0, 500, 502].includes(code)) expect(w.text()).toContain('重新读取不等于已取得上次保存回执')
  },
)
it.each([400, 403])(
  'correction for bad input or age %i permits explicit private save',
  async (code) => {
    vi.mocked(personalCooperationApi.save).mockRejectedValueOnce(
      new ApiError(code, {
        code: code === 403 ? 'AGE_FLOW_UNAVAILABLE' : 'INVALID_REQUEST',
        message: '拒绝本次授权',
      }),
    )
    const { w } = await setup()
    await choose(w)
    await w.get('#personal-cooperation-use').setValue(true)
    await confirm(w).setValue(true)
    await submit(w)
    expect(w.find('form').exists()).toBe(true)
    await w.get('#personal-cooperation-use').setValue(false)
    await confirm(w).setValue(true)
    await submit(w)
    expect(personalCooperationApi.save).toHaveBeenCalledTimes(2)
  },
)
it.each([401, 403, 404])('denied write %i clears private inputs and saved state', async (code) => {
  vi.mocked(personalCooperationApi.save).mockRejectedValueOnce(
    new ApiError(code, { code: 'DENIED', message: '不可保存' }),
  )
  const { w } = await setup()
  await choose(w)
  await submit(w)
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('已保存选择')
})
it.each([401, 403, 404])('denied read %i never exposes form', async (code) => {
  vi.mocked(personalCooperationApi.read).mockRejectedValueOnce(
    new ApiError(code, { code: 'DENIED', message: '不可读取' }),
  )
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(false)
})
it('read error recovers manually; failed reload hides stale form and blocks writes', async () => {
  vi.mocked(personalCooperationApi.read).mockRejectedValueOnce(new Error('首次失败'))
  const { w } = await setup()
  await button(w, '重新加载').trigger('click')
  await flushPromises()
  expect(w.find('form').exists()).toBe(true)
  vi.mocked(personalCooperationApi.read).mockRejectedValueOnce(
    new ApiError(503, { code: 'TEST', message: '重读失败' }),
  )
  await button(w, '读取服务器状态').trigger('click')
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).toContain('重读失败')
})
it('saving rejects double submit and a programmatic reload', async () => {
  const pending = deferred<CooperationPreference>()
  vi.mocked(personalCooperationApi.save).mockReturnValueOnce(pending.promise)
  const { w } = await setup()
  await choose(w)
  await submit(w)
  await submit(w)
  expect(personalCooperationApi.save).toHaveBeenCalledTimes(1)
  expect(button(w, '读取服务器状态').attributes('disabled')).toBeDefined()
  pending.resolve({
    version: 1,
    mode: 'BOTH_ACCEPTED',
    useForMatching: false,
    displaySummary: false,
  })
  await flushPromises()
})
it.each(['account', 'auth'])('late save cannot overwrite changed %s', async (kind) => {
  const pending = deferred<CooperationPreference>()
  vi.mocked(personalCooperationApi.save).mockReturnValueOnce(pending.promise)
  const { w, session } = await setup()
  await choose(w)
  await submit(w)
  if (kind === 'account') session.user = { ...session.user!, id: '2' }
  else session.authGeneration++
  await flushPromises()
  pending.resolve({
    version: 1,
    mode: 'BOTH_ACCEPTED',
    useForMatching: false,
    displaySummary: false,
  })
  await flushPromises()
  expect(w.text()).not.toContain('个人合作方式与授权已保存')
  expect(w.get('#personal-cooperation-mode').element).toHaveProperty('value', 'UNKNOWN')
})
it('logout clears pending private fields and ignores late failure', async () => {
  const pending = deferred<CooperationPreference>()
  vi.mocked(personalCooperationApi.save).mockReturnValueOnce(pending.promise)
  const { w, session } = await setup()
  await choose(w)
  await submit(w)
  session.user = null
  await flushPromises()
  pending.reject(new Error('旧私有错误'))
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('旧私有错误')
})
it('late read cannot restore previous account intent', async () => {
  const pending = deferred<CooperationPreference>()
  vi.mocked(personalCooperationApi.read).mockReturnValueOnce(pending.promise)
  const { w, session } = await setup()
  session.user = { ...session.user!, id: '2' }
  await flushPromises()
  pending.resolve({ version: 7, mode: 'OFFLINE_ONLY', useForMatching: true, displaySummary: true })
  await flushPromises()
  expect(w.get('#personal-cooperation-mode').element).toHaveProperty('value', 'UNKNOWN')
})
