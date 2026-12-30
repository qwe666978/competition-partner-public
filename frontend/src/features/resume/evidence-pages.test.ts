import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { useSessionStore } from '../../stores/session'
import { ApiError } from '../../api/http'
import { evidenceApi, saveEvidence } from './evidence-api'
import { item } from './testFixtures'
import Page from './ExperienceEvidencePage.vue'
vi.mock('./evidence-api', async (original) => ({
  ...(await original<typeof import('./evidence-api')>()),
  evidenceApi: { context: vi.fn(), upload: vi.fn(), download: vi.fn() },
  saveEvidence: vi.fn(),
}))
const evidence = {
  id: '22222222-2222-4222-8222-222222222222',
  experienceId: item.id,
  version: 2,
  awardId: null,
  mediaType: 'image/png' as const,
  byteSize: 3,
  createdAt: '2026-11-25T00:00:00Z',
}
const context = () => ({ view: { experienceId: item.id, version: 2, files: [] }, awards: [] })
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(evidenceApi.context).mockResolvedValue(context())
  vi.mocked(evidenceApi.upload).mockResolvedValue(evidence)
})
const wrappers: VueWrapper[] = []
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
      { path: '/test/:id/:version', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>test</p>' } },
    ],
  })
  await router.push('/test/' + item.id + '/2')
  const w = mount(Page, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session, router }
}
const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!

async function select(w: VueWrapper) {
  const input = w.get('input[type=file]')
  Object.defineProperty(input.element, 'files', {
    value: [new File(['abc'], 'synthetic.png', { type: 'image/png' })],
    configurable: true,
  })
  await input.trigger('change')
  await w.get('input[type=checkbox]').setValue(true)
}
async function submit(w: VueWrapper) {
  await w.get('form').trigger('submit')
  await flushPromises()
}
it('guest never reads private evidence', async () => {
  const { w } = await setup(false)
  expect(evidenceApi.context).not.toHaveBeenCalled()
  expect(w.text()).toContain('登录后继续')
})
it('empty version has explicit confirmation and exact successful upload', async () => {
  const { w } = await setup()
  expect(w.text()).toContain('本版本暂未关联材料')
  await submit(w)
  expect(evidenceApi.upload).not.toHaveBeenCalled()
  await select(w)
  await submit(w)
  expect(evidenceApi.upload).toHaveBeenCalledWith(
    item.id,
    2,
    expect.any(File),
    null,
    expect.any(String),
    [],
  )
  expect(w.text()).toContain('材料已上传到第 2 版，尚未提交审核')
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).toContain('下方列表是上传前读取的状态')
})
it.each([0, 500, 502])('unknown %s retry preserves same file target and key', async (status) => {
  vi.mocked(evidenceApi.upload).mockRejectedValueOnce(
    new ApiError(status, { code: 'UNKNOWN', message: '未知' }),
  )
  const { w } = await setup()
  await select(w)
  await submit(w)
  const first = vi.mocked(evidenceApi.upload).mock.calls[0]
  await submit(w)
  expect(evidenceApi.upload).toHaveBeenCalledTimes(1)
  await button(w, '重试原材料上传').trigger('click')
  await flushPromises()
  expect(vi.mocked(evidenceApi.upload).mock.calls[1]).toEqual(first)
})
it.each([401, 403, 404])('%s clears private selection and list', async (status) => {
  vi.mocked(evidenceApi.upload).mockRejectedValue(
    new ApiError(status, { code: 'DENIED', message: '拒绝' }),
  )
  const { w } = await setup()
  await select(w)
  await submit(w)
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('synthetic.png')
})
it.each([409, 429])('%s blocks and requires explicit reread', async (status) => {
  vi.mocked(evidenceApi.upload).mockRejectedValue(
    new ApiError(status, { code: 'BLOCKED', message: '变化' }),
  )
  const { w } = await setup()
  await select(w)
  await submit(w)
  await submit(w)
  expect(evidenceApi.upload).toHaveBeenCalledTimes(1)
  await button(w, '重新读取材料').trigger('click')
  await button(w, '确认放弃并重新读取').trigger('click')
  await flushPromises()
  expect(evidenceApi.context).toHaveBeenCalledTimes(2)
  expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', false)
})
it('selection change resets confirmation and invalid MIME prevents upload', async () => {
  const { w } = await setup()
  await select(w)
  const input = w.get('input[type=file]')
  Object.defineProperty(input.element, 'files', {
    value: [new File(['abc'], 'bad.html', { type: 'text/html' })],
    configurable: true,
  })
  await input.trigger('change')
  await submit(w)
  expect(evidenceApi.upload).not.toHaveBeenCalled()
  expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', false)
  expect(w.text()).toContain('仅支持')
})
it('a denied reread clears selected file and later retry needs no discard confirmation', async () => {
  const { w } = await setup()
  await select(w)
  vi.mocked(evidenceApi.context).mockRejectedValueOnce(
    new ApiError(404, { code: 'DENIED', message: '未找到' }),
  )
  await button(w, '重新读取材料').trigger('click')
  await button(w, '确认放弃并重新读取').trigger('click')
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
  await button(w, '重新加载').trigger('click')
  await flushPromises()
  expect(evidenceApi.context).toHaveBeenCalledTimes(3)
  expect(w.find('form').exists()).toBe(true)
  expect(w.get('input[type=checkbox]').element).toHaveProperty('checked', false)
})
it('full list blocks uploading but keeps download controls', async () => {
  vi.mocked(evidenceApi.context).mockResolvedValue({
    ...context(),
    view: {
      ...context().view,
      files: Array.from({ length: 5 }, (_, i) => ({
        ...evidence,
        id: `22222222-2222-4222-8222-22222222222${i}`,
      })),
    },
  })
  const { w } = await setup()
  expect(w.text()).toContain('已达到5份上限')
  expect(w.get('fieldset').attributes('disabled')).toBeDefined()
  expect(button(w, '下载材料 1').exists()).toBe(true)
})
it('late upload after logout cannot expose a receipt', async () => {
  let done!: (v: typeof evidence) => void
  vi.mocked(evidenceApi.upload).mockReturnValue(new Promise((r) => (done = r)))
  const { w, session } = await setup()
  await select(w)
  await w.get('form').trigger('submit')
  session.user = null
  await flushPromises()
  done(evidence)
  await flushPromises()
  expect(w.text()).not.toContain('材料已上传')
})
it('late download after logout cannot save private blob', async () => {
  vi.mocked(evidenceApi.context).mockResolvedValue({
    ...context(),
    view: { ...context().view, files: [evidence] },
  })
  let done!: (v: Blob) => void
  vi.mocked(evidenceApi.download).mockReturnValue(new Promise((r) => (done = r)))
  const { w, session } = await setup()
  await button(w, '下载材料 1').trigger('click')
  session.user = null
  await flushPromises()
  done(new Blob(['abc'], { type: 'image/png' }))
  await flushPromises()
  expect(saveEvidence).not.toHaveBeenCalled()
})
