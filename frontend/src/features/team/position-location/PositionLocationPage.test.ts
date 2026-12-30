import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { positionLocationApi } from './api'
import { context } from './testFixtures'
import Page from './PositionLocationPage.vue'
vi.mock('./api', () => ({ positionLocationApi: { context: vi.fn(), save: vi.fn() } }))
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(positionLocationApi.context).mockResolvedValue(structuredClone(context))
  vi.mocked(positionLocationApi.save).mockResolvedValue({
    id: '11',
    version: 2,
    lifecycle: 'ACTIVE',
  })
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
      email: 'schedule@example.test',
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
      { path: '/test/:id', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>测试页面</p>' } },
    ],
  })
  await router.push('/test/11')
  const w = mount(Page, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session, router }
}
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
const confirm = (w: VueWrapper) => w.get('#position-location-confirm')
async function choose(w: VueWrapper) {
  await w.get('#location-mode-0').setValue('ANY_CITY')
  await confirm(w).setValue(true)
}
async function submit(w: VueWrapper) {
  await w.get('form').trigger('submit')
  await flushPromises()
}
it('guest never requests private context', async () => {
  const { w } = await setup(false)
  expect(w.text()).toContain('登录后继续')
  expect(positionLocationApi.context).not.toHaveBeenCalled()
})
it('explicit confirmation saves only location fields', async () => {
  const { w } = await setup()
  await choose(w)
  await submit(w)
  expect(positionLocationApi.save).toHaveBeenCalledWith(
    '11',
    { expectedVersion: 1, positions: [{ positionCode: 'DEV', mode: 'ANY_CITY', cityIds: [] }] },
    expect.any(String),
  )
})
it.each(['PENDING', 'APPROVED', 'SPORTS', 'VERSION'])('%s blocks writing', async (kind) => {
  const c = structuredClone(context)
  if (kind === 'VERSION') c.team.version++
  else if (kind === 'SPORTS') c.source!.content.categoryCode = 'SPORTS'
  else {
    c.team.reviewStatus = kind
    c.draft.reviewStatus = kind
  }
  vi.mocked(positionLocationApi.context).mockResolvedValue(c)
  const { w } = await setup()
  await w.get('form').trigger('submit')
  expect(positionLocationApi.save).not.toHaveBeenCalled()
  expect(w.get('fieldset').attributes('disabled')).toBeDefined()
})
it('409 keeps input and requires reread', async () => {
  vi.mocked(positionLocationApi.save).mockRejectedValue(
    new ApiError(409, { code: 'CHANGED', message: '版本变化' }),
  )
  const { w } = await setup()
  await choose(w)
  await submit(w)
  expect(w.text()).toContain('当前输入已保留')
  expect(w.get('#location-mode-0').element).toHaveProperty('value', 'ANY_CITY')
})
it('unknown result retries identical body and key', async () => {
  vi.mocked(positionLocationApi.save).mockRejectedValueOnce(
    new ApiError(0, { code: 'NETWORK', message: '断线' }),
  )
  const { w } = await setup()
  await choose(w)
  await submit(w)
  const original = vi.mocked(positionLocationApi.save).mock.calls[0]
  await button(w, '重试原保存').trigger('click')
  await flushPromises()
  expect(vi.mocked(positionLocationApi.save).mock.calls[1]).toEqual(original)
})
it('session switch clears private form', async () => {
  const { w, session } = await setup()
  await choose(w)
  session.user = null
  await flushPromises()
  expect(w.find('#location-mode-0').exists()).toBe(false)
})
