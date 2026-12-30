import { beforeEach, afterEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { sportSettingsApi as api } from './api'
import Page from './PersonalSportPage.vue'
vi.mock('./api', () => ({
  sportSettingsApi: {
    readIntent: vi.fn(),
    saveIntent: vi.fn(),
    readConsent: vi.fn(),
    saveConsent: vi.fn(),
    catalog: vi.fn(),
  },
}))
const sport = { id: '1', code: 'AA', name: '合成球类', enabled: true }
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(api.readIntent).mockResolvedValue({ version: 0, mode: 'UNKNOWN', sports: [] })
  vi.mocked(api.readConsent).mockResolvedValue({ version: 0, useForMatching: false })
  vi.mocked(api.catalog).mockResolvedValue({
    page: 1,
    size: 20,
    total: 1,
    items: [{ id: sport.id, code: sport.code, name: sport.name }],
  })
  vi.mocked(api.saveIntent).mockImplementation(async (v, c) => ({
    version: v + 1,
    mode: c.mode,
    sports: c.sportIds.map((id) => ({ ...sport, id })),
  }))
  vi.mocked(api.saveConsent).mockImplementation(async (v, useForMatching) => ({
    version: v + 1,
    useForMatching,
  }))
})
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))
async function setup(guest = false) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (!guest)
    session.user = {
      id: '1',
      email: 'synthetic@example.invalid',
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
      { path: '/account/personal-sport', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>其他页</p>' } },
    ],
  })
  await router.push('/account/personal-sport')
  const w = mount(Page, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session }
}
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
it('loading private intent is not shown as default or editable', async () => {
  let finish!: (v: { version: number; mode: 'UNKNOWN'; sports: [] }) => void
  vi.mocked(api.readIntent).mockReturnValueOnce(
    new Promise((resolve) => {
      finish = resolve
    }),
  )
  const { w } = await setup()
  expect(w.find('[data-testid="sport-intent-form"]').exists()).toBe(false)
  expect(w.text()).not.toContain('已保存：未填写')
  finish({ version: 0, mode: 'UNKNOWN', sports: [] })
  await flushPromises()
  expect(w.find('[data-testid="sport-intent-form"]').exists()).toBe(true)
})
it('catalog pages retain selections and search resets the page without saving', async () => {
  vi.mocked(api.catalog)
    .mockResolvedValueOnce({ page: 1, size: 20, total: 21, items: [sport] })
    .mockResolvedValueOnce({
      page: 2,
      size: 20,
      total: 21,
      items: [{ id: '2', code: 'BB', name: '合成第二页' }],
    })
    .mockResolvedValueOnce({ page: 1, size: 20, total: 0, items: [] })
  const { w } = await setup()
  await w.get('#sport-mode').setValue('SELECTED')
  await w.get('input[value="1"]').setValue(true)
  await button(w, '下一页项目').trigger('click')
  await flushPromises()
  expect(api.catalog).toHaveBeenLastCalledWith(2, '')
  expect(w.get('ul[aria-label="本次已选项目"]').text()).toContain('合成球类')
  await w.get('#sport-search').setValue('没有的项目')
  await button(w, '查找项目').trigger('click')
  await flushPromises()
  expect(api.catalog).toHaveBeenLastCalledWith(1, '没有的项目')
  expect(api.saveIntent).not.toHaveBeenCalled()
})
it('age rejection preserves choice and allows an explicit correction', async () => {
  vi.mocked(api.saveConsent).mockRejectedValueOnce(
    new ApiError(403, { code: 'AGE_FLOW_UNAVAILABLE', message: '仅成年开启' }),
  )
  const { w } = await setup()
  await w.get('#sport-use').setValue(true)
  await w.get('#sport-consent-confirm').setValue(true)
  await submit(w, 'consent')
  expect(w.get('#sport-use').element).toHaveProperty('checked', true)
  expect(w.get('#sport-use').attributes('disabled')).toBeUndefined()
  expect(w.text()).toContain('已保留选择')
})
async function submit(w: VueWrapper, panel = 'intent') {
  await w.get(`[data-testid="sport-${panel}-form"]`).trigger('submit')
  await flushPromises()
}
async function chooseNone(w: VueWrapper) {
  await w.get('#sport-mode').setValue('NONE')
  await w.get('#sport-intent-confirm').setValue(true)
}
it('guest never fetches private intent, consent or catalog', async () => {
  const { w } = await setup(true)
  expect(api.readIntent).not.toHaveBeenCalled()
  expect(api.readConsent).not.toHaveBeenCalled()
  expect(api.catalog).not.toHaveBeenCalled()
  expect(w.find('form').exists()).toBe(false)
})
it('default is not an explicit none, two independent confirmations, no automatic writes', async () => {
  const { w } = await setup()
  expect(w.get('#sport-mode').element).toHaveProperty('value', 'UNKNOWN')
  expect(w.get('#sport-use').element).toHaveProperty('checked', false)
  await submit(w)
  await submit(w, 'consent')
  expect(api.saveIntent).not.toHaveBeenCalled()
  expect(api.saveConsent).not.toHaveBeenCalled()
})
it('private selection needs confirmation and never saves consent', async () => {
  const { w } = await setup()
  await w.get('#sport-mode').setValue('SELECTED')
  await w.get('input[value="1"]').setValue(true)
  await submit(w)
  expect(api.saveIntent).not.toHaveBeenCalled()
  await w.get('#sport-intent-confirm').setValue(true)
  await submit(w)
  expect(api.saveIntent).toHaveBeenCalledExactlyOnceWith(0, { mode: 'SELECTED', sportIds: ['1'] })
  expect(api.saveConsent).not.toHaveBeenCalled()
  expect(w.text()).toContain('本项设置已保存')
})
it('grant and revoke preserve private intent, do not write another endpoint', async () => {
  const { w } = await setup()
  await w.get('#sport-use').setValue(true)
  await w.get('#sport-consent-confirm').setValue(true)
  await submit(w, 'consent')
  expect(api.saveConsent).toHaveBeenLastCalledWith(0, true)
  await w.get('#sport-use').setValue(false)
  await w.get('#sport-consent-confirm').setValue(true)
  await submit(w, 'consent')
  expect(api.saveConsent).toHaveBeenLastCalledWith(1, false)
  expect(api.saveIntent).not.toHaveBeenCalled()
})
it('editing after confirmation clears confirmation', async () => {
  const { w } = await setup()
  await chooseNone(w)
  await w.get('#sport-mode').setValue('UNKNOWN')
  expect(w.get('#sport-intent-confirm').element).toHaveProperty('checked', false)
  await submit(w)
  expect(api.saveIntent).not.toHaveBeenCalled()
})
it('disabled saved choices stay visible, cannot save selected but can explicitly clear', async () => {
  vi.mocked(api.readIntent).mockResolvedValue({
    version: 3,
    mode: 'SELECTED',
    sports: [{ ...sport, enabled: false }],
  })
  vi.mocked(api.catalog).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  const { w } = await setup()
  expect(w.text()).toContain('已停用')
  expect(button(w, '保存运动意愿').attributes('disabled')).toBeDefined()
  await chooseNone(w)
  await submit(w)
  expect(api.saveIntent).toHaveBeenCalledExactlyOnceWith(3, { mode: 'NONE', sportIds: [] })
})
it('empty catalog never invents a choice, NONE can still be saved', async () => {
  vi.mocked(api.catalog).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  const { w } = await setup()
  await w.get('#sport-mode').setValue('SELECTED')
  expect(w.text()).toContain('没有可选择的启用项目')
  expect(w.text()).toContain('请联系本机管理员')
  expect(w.find('a[href="/admin/matching-sports"]').exists()).toBe(false)
  await submit(w)
  expect(api.saveIntent).not.toHaveBeenCalled()
  await chooseNone(w)
  await submit(w)
  expect(api.saveIntent).toHaveBeenCalledOnce()
})
it('conflict retains draft and blocks writes until explicit confirmed reload', async () => {
  vi.mocked(api.saveIntent).mockRejectedValueOnce(
    new ApiError(409, { code: 'CHANGED', message: '版本变化' }),
  )
  const { w } = await setup()
  await chooseNone(w)
  await submit(w)
  expect(w.get('#sport-mode').element).toHaveProperty('value', 'NONE')
  expect(w.text()).toContain('尚未保存')
  await submit(w)
  expect(api.saveIntent).toHaveBeenCalledOnce()
  await button(w, '读取运动意愿').trigger('click')
  expect(w.text()).toContain('放弃本项')
  await button(w, '确认重读运动意愿').trigger('click')
  await flushPromises()
  expect(w.get('#sport-mode').element).toHaveProperty('value', 'UNKNOWN')
})
it('uncertain save does not retry and leaves the independent consent usable', async () => {
  vi.mocked(api.saveIntent).mockRejectedValueOnce(new Error('断网'))
  const { w } = await setup()
  await chooseNone(w)
  await submit(w)
  expect(w.text()).toContain('保存结果尚未确认')
  await submit(w)
  expect(api.saveIntent).toHaveBeenCalledOnce()
  await w.get('#sport-use').setValue(true)
  await w.get('#sport-consent-confirm').setValue(true)
  await submit(w, 'consent')
  expect(api.saveConsent).toHaveBeenCalledOnce()
})
it.each([401, 403, 404])('read %i exposes no editable intent', async (status) => {
  vi.mocked(api.readIntent).mockRejectedValue(
    new ApiError(status, { code: 'DENIED', message: '不可读' }),
  )
  const { w } = await setup()
  expect(w.find('[data-testid="sport-intent-form"]').exists()).toBe(false)
  expect(w.find('[data-testid="sport-consent-form"]').exists()).toBe(true)
})
it('late save after logout cannot restore private data or success feedback', async () => {
  let finish!: (v: { version: number; mode: 'NONE'; sports: [] }) => void
  vi.mocked(api.saveIntent).mockReturnValueOnce(
    new Promise((resolve) => {
      finish = resolve
    }),
  )
  const { w, session } = await setup()
  await chooseNone(w)
  await w.get('[data-testid="sport-intent-form"]').trigger('submit')
  session.user = null
  await flushPromises()
  finish({ version: 1, mode: 'NONE', sports: [] })
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('本项设置已保存')
})
