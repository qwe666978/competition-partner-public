import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { defineComponent, ref } from 'vue'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { scaleApi as api, type ScaleDetail } from './api'
import Panel from './AdminSportLevelScalesPanel.vue'
vi.mock('./api', async (original) => ({
  ...(await original<typeof import('./api')>()),
  scaleApi: { list: vi.fn(), detail: vi.fn(), write: vi.fn() },
}))
const entry: ScaleDetail = {
  id: '8',
  sportId: '5',
  code: 'SYNTH_V1',
  name: '合成量表',
  enabled: false,
  version: 1,
  levelCount: 2,
  levels: [
    { index: 0, code: 'LEVEL_B', name: '合成乙' },
    { index: 1, code: 'LEVEL_A', name: '合成甲' },
  ],
}
const result = { items: [entry], page: 1, size: 20, total: 1 }
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(api.list).mockResolvedValue(structuredClone(result))
  vi.mocked(api.detail).mockResolvedValue(structuredClone(entry))
  vi.mocked(api.write).mockResolvedValue(structuredClone(entry))
})
afterEach(() => {
  wrappers.splice(0).forEach((w) => w.unmount())
  vi.restoreAllMocks()
})
async function setup(role: string | null = 'ADMIN') {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (role)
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
      emailVerified: false,
      version: 1,
      roles: [role],
    }
  const parent = ref({ id: '5', code: 'PARENT', name: '合成项目', enabled: false, version: 1 })
  const Host = defineComponent({
    components: { Panel },
    setup: () => ({ parent }),
    template: '<Panel :sport="parent" />',
  })
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', component: Host },
      { path: '/:pathMatch(.*)*', component: { template: '<p>其他页面</p>' } },
    ],
  })
  await router.push('/')
  await router.isReady()
  const w = mount({ template: '<router-view />' }, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session, parent, router }
}
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
async function fill(w: VueWrapper) {
  await w.get('#scale-code').setValue('SYNTH_V1')
  await w.get('#scale-name').setValue('合成量表')
  for (let i = 0; i < 2; i++) {
    await w.findAll('[data-level-code]')[i]!.setValue(i === 0 ? 'LEVEL_B' : 'LEVEL_A')
    await w.findAll('[data-level-name]')[i]!.setValue(i === 0 ? '合成乙' : '合成甲')
  }
  await w.get('#scale-reason').setValue('核对')
  await w.get('#scale-confirm').setValue(true)
}
async function save(w: VueWrapper) {
  await w.get('.scale-editor form').trigger('submit')
  await flushPromises()
}
it.each([null, 'USER', 'MODERATOR'])(
  'non-admin does not fetch or show maintenance forms %s',
  async (role) => {
    const { w } = await setup(role)
    expect(api.list).not.toHaveBeenCalled()
    expect(w.find('form').exists()).toBe(false)
  },
)
it('requires explicit confirmation and resets it when definition changes', async () => {
  const { w } = await setup()
  expect(api.write).not.toHaveBeenCalled()
  await fill(w)
  await w.get('#scale-name').setValue('合成改名')
  await save(w)
  expect(api.write).not.toHaveBeenCalled()
  await w.get('#scale-confirm').setValue(true)
  await save(w)
  expect(api.write).toHaveBeenCalledExactlyOnceWith('5', {
    kind: 'create',
    code: 'SYNTH_V1',
    name: '合成改名',
    reason: '核对',
    levels: [
      { code: 'LEVEL_B', name: '合成乙' },
      { code: 'LEVEL_A', name: '合成甲' },
    ],
  })
})
it('supports explicit order, minimum two and maximum twenty without saving automatically', async () => {
  const { w } = await setup()
  await fill(w)
  await w.get('[aria-label="下移第1项"]').trigger('click')
  expect(w.findAll('[data-level-code]')[0]!.element).toHaveProperty('value', 'LEVEL_A')
  expect(w.get('#scale-confirm').element).toHaveProperty('checked', false)
  expect(w.get('[aria-label="移除第1项"]').attributes('disabled')).toBeDefined()
  for (let i = 2; i < 20; i++) await button(w, '添加等级').trigger('click')
  expect(w.findAll('[data-level-code]')).toHaveLength(20)
  expect(button(w, '添加等级').attributes('disabled')).toBeDefined()
  await w.get('[aria-label="移除第20项"]').trigger('click')
  expect(w.findAll('[data-level-code]')).toHaveLength(19)
  expect(api.write).not.toHaveBeenCalled()
})
it('reads a full definition before enabling; definition has no editing fields', async () => {
  const { w } = await setup()
  await w.get('[aria-label="查看量表 SYNTH_V1"]').trigger('click')
  await flushPromises()
  expect(api.detail).toHaveBeenCalledExactlyOnceWith('5', '8')
  expect(w.find('#scale-code').exists()).toBe(false)
  expect(w.get('[aria-label="已保存的等级顺序"]').text()).toContain('LEVEL_B')
  await w.get('#scale-reason').setValue('启用核对')
  await w.get('#scale-confirm').setValue(true)
  await save(w)
  expect(api.write).toHaveBeenCalledExactlyOnceWith('5', {
    kind: 'state',
    scale: entry,
    enabled: true,
    reason: '启用核对',
  })
})
it.each([0, 409, 429, 500])(
  'uncertain or rejected write blocks retries until explicit reread %s',
  async (status) => {
    vi.mocked(api.write).mockRejectedValue(
      new ApiError(status, { code: 'TEST', message: '合成失败' }),
    )
    const { w } = await setup()
    await fill(w)
    await save(w)
    await save(w)
    expect(api.write).toHaveBeenCalledTimes(1)
    await button(w, '重新读取量表').trigger('click')
    expect(w.text()).toContain('继续读取会放弃')
    await button(w, '确认放弃并重新读取').trigger('click')
    await flushPromises()
    expect(w.get('fieldset').attributes('disabled')).toBeUndefined()
    expect(w.get('#scale-confirm').element).toHaveProperty('checked', false)
    expect(w.text()).not.toContain('量表操作已保存')
  },
)
it.each([401, 403])(
  'permission loss hides writes and has no automatic retry %s',
  async (status) => {
    vi.mocked(api.write).mockRejectedValue(
      new ApiError(status, { code: 'DENIED', message: '权限变化' }),
    )
    const { w } = await setup()
    await fill(w)
    await save(w)
    expect(api.write).toHaveBeenCalledTimes(1)
    expect(w.find('.scale-editor form').exists()).toBe(false)
  },
)
it.each([404, 500])('failed initial read offers no fake empty editor %s', async (status) => {
  vi.mocked(api.list).mockRejectedValue(
    new ApiError(status, { code: 'UNAVAILABLE', message: '读取失败' }),
  )
  const { w } = await setup()
  expect(w.find('form').exists()).toBe(false)
  expect(api.write).not.toHaveBeenCalled()
})
it('empty and paginated searches remain ordinary dictionary browsing', async () => {
  vi.mocked(api.list).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  const { w } = await setup()
  expect(w.text()).toContain('没有匹配的量表版本')
  await w.get('#scale-search').setValue('合成')
  await w.get('.catalog-search').trigger('submit')
  await flushPromises()
  expect(api.list).toHaveBeenLastCalledWith('5', 1, '合成')
  expect(api.write).not.toHaveBeenCalled()
})
it('late parent detail cannot populate the new parent', async () => {
  let resolve!: (value: ScaleDetail) => void
  vi.mocked(api.detail).mockImplementation(
    () =>
      new Promise((r) => {
        resolve = r
      }),
  )
  const { w, parent } = await setup()
  await w.get('[aria-label="查看量表 SYNTH_V1"]').trigger('click')
  vi.mocked(api.list).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  parent.value = { ...parent.value, id: '6', name: '另一项目' }
  await flushPromises()
  resolve(entry)
  await flushPromises()
  expect(w.find('[aria-label="已保存的等级顺序"]').exists()).toBe(false)
  expect(api.list).toHaveBeenLastCalledWith('6', 1, '')
})
it('late save after identity change cannot announce another users success', async () => {
  let resolve!: (value: ScaleDetail) => void
  vi.mocked(api.write).mockImplementation(
    () =>
      new Promise((r) => {
        resolve = r
      }),
  )
  const { w, session } = await setup()
  await fill(w)
  await w.get('.scale-editor form').trigger('submit')
  session.user = { ...session.user!, id: '2' }
  session.authGeneration++
  await flushPromises()
  resolve(entry)
  await flushPromises()
  expect(w.text()).not.toContain('量表操作已保存')
  expect(w.get('#scale-code').element).toHaveProperty('value', '')
})
it('busy submission prevents duplicate writes and route leave', async () => {
  let resolve!: (value: ScaleDetail) => void
  vi.mocked(api.write).mockImplementation(
    () =>
      new Promise((r) => {
        resolve = r
      }),
  )
  const { w, router } = await setup()
  await fill(w)
  await w.get('.scale-editor form').trigger('submit')
  await w.get('.scale-editor form').trigger('submit')
  await router.push('/other')
  expect(router.currentRoute.value.path).toBe('/')
  expect(api.write).toHaveBeenCalledTimes(1)
  resolve(entry)
  await flushPromises()
})
it('dirty route leave can be cancelled and return requires explicit discard', async () => {
  const { w, router } = await setup()
  await w.get('#scale-code').setValue('DRAFT')
  vi.spyOn(window, 'confirm').mockReturnValue(false)
  await router.push('/other')
  expect(router.currentRoute.value.path).toBe('/')
  await button(w, '返回项目词典').trigger('click')
  expect(w.findComponent(Panel).emitted('close')).toBeUndefined()
  await button(w, '继续维护量表').trigger('click')
  expect(w.get('#scale-code').element).toHaveProperty('value', 'DRAFT')
  await button(w, '返回项目词典').trigger('click')
  await button(w, '确认放弃并返回').trigger('click')
  expect(w.findComponent(Panel).emitted('close')).toHaveLength(1)
})
