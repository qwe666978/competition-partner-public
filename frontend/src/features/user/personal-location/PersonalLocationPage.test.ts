import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { personalLocationApi } from './api'
import { type LocationPreference } from './model'
const empty: LocationPreference = {
  version: 0,
  mode: 'UNKNOWN',
  cities: [],
  unavailableCityIds: [],
  useForMatching: false,
  displaySummary: false,
}
import Page from './PersonalLocationPage.vue'
vi.mock('./api', () => ({ personalLocationApi: { read: vi.fn(), save: vi.fn() } }))
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(personalLocationApi.read).mockResolvedValue({ ...empty })
  vi.mocked(personalLocationApi.save).mockImplementation(async (body) => ({
    version: body.expectedVersion + 1,
    mode: body.mode,
    cities: [],
    unavailableCityIds: [],
    useForMatching: body.useForMatching,
    displaySummary: body.displaySummary,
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
      { path: '/account/personal-location', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>测试页面</p>' } },
    ],
  })
  await router.push('/account/personal-location')
  const w = mount(Page, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session, router }
}

const button = (w: VueWrapper, name = '保存个人接受城市') =>
  w.findAll('button').find((b) => b.text() === name)!
const confirm = (w: VueWrapper) => w.get('#personal-location-confirm')
async function choose(w: VueWrapper) {
  await w.get('#personal-location-mode').setValue('ANY_CITY')
  await confirm(w).setValue(true)
}
async function submit(w: VueWrapper) {
  await w.get('form').trigger('submit')
  await flushPromises()
}
it('guest never reads private cities', async () => {
  const { w } = await setup(false)
  expect(w.text()).toContain('登录后继续')
  expect(personalLocationApi.read).not.toHaveBeenCalled()
})
it('explicitly confirms minimal save body', async () => {
  const { w } = await setup()
  await choose(w)
  await submit(w)
  expect(personalLocationApi.save).toHaveBeenCalledWith({
    expectedVersion: 0,
    mode: 'ANY_CITY',
    cityIds: [],
    useForMatching: false,
    displaySummary: false,
  })
})
it('grant dependency rejects without silently changing switches', async () => {
  const { w } = await setup()
  await w.get('#personal-location-display').setValue(true)
  expect(w.text()).toContain('摘要展示尚未允许匹配使用')
  await submit(w)
  expect(personalLocationApi.save).not.toHaveBeenCalled()
})
it('network uncertainty requires read instead of retry write', async () => {
  vi.mocked(personalLocationApi.save).mockRejectedValue(
    new ApiError(0, { code: 'NETWORK', message: '断线' }),
  )
  const { w } = await setup()
  await choose(w)
  await submit(w)
  expect(w.text()).toContain('不会自动重试保存')
  await submit(w)
  expect(personalLocationApi.save).toHaveBeenCalledTimes(1)
})
it('409 preserves choice and blocks new save', async () => {
  vi.mocked(personalLocationApi.save).mockRejectedValue(
    new ApiError(409, { code: 'CHANGED', message: '版本变化' }),
  )
  const { w } = await setup()
  await choose(w)
  await submit(w)
  expect(w.text()).toContain('本页选择已保留')
  expect(button(w).attributes('disabled')).toBeDefined()
})
it('identity changes clear private form', async () => {
  const { w, session } = await setup()
  await choose(w)
  session.user = null
  await flushPromises()
  expect(w.find('#personal-location-mode').exists()).toBe(false)
})
it('disabled private choices permit grant reduction', async () => {
  vi.mocked(personalLocationApi.read).mockResolvedValue({
    version: 2,
    mode: 'SELECTED_CITIES',
    cities: [{ id: '4', regionName: '合成', cityName: '私人城市' }],
    unavailableCityIds: ['4'],
    useForMatching: true,
    displaySummary: true,
  })
  const { w } = await setup()
  expect(w.text()).toContain('已停用')
  await w.get('#personal-location-use').setValue(false)
  await w.get('#personal-location-display').setValue(false)
  await confirm(w).setValue(true)
  expect(button(w).attributes('disabled')).toBeUndefined()
  await submit(w)
  expect(personalLocationApi.save).toHaveBeenCalledWith({
    expectedVersion: 2,
    mode: 'SELECTED_CITIES',
    cityIds: ['4'],
    useForMatching: false,
    displaySummary: false,
  })
})
