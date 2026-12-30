import { afterEach, beforeEach, it, expect, vi } from 'vitest'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { useSessionStore } from '../../stores/session'
import { ApiError, http } from '../../api/http'
import { experienceApi } from './api'
import { item } from './testFixtures'
import Create from './ExperienceCreatePage.vue'
import List from './ExperienceListPage.vue'
import Detail from './ExperienceDetailPage.vue'
vi.mock('./api', () => ({ experienceApi: { create: vi.fn(), list: vi.fn(), detail: vi.fn() } }))
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.spyOn(http, 'get').mockResolvedValue({
    data: {
      data: [
        {
          id: item.id,
          version: item.version,
          publiclyVisible: true,
          materialReview: 'APPROVED',
        },
      ],
    },
  })
  vi.mocked(experienceApi.create).mockResolvedValue(item)
  vi.mocked(experienceApi.detail).mockResolvedValue(item)
  vi.mocked(experienceApi.list).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
})
afterEach(() => {
  wrappers.splice(0).forEach((w) => w.unmount())
  vi.restoreAllMocks()
})
async function setup(component = Create, signedIn = true) {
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
      { path: '/test/:id', component },
      { path: '/:pathMatch(.*)*', component: { template: '<p>test</p>' } },
    ],
  })
  await router.push('/test/' + item.id)
  const w = mount(component, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session }
}
async function fill(w: VueWrapper) {
  await w.get('#experience-title').setValue(item.title)
  await w.get('#experience-domain').setValue('TECHNOLOGY')
  await w.get('input[type=checkbox]').setValue(true)
}
async function submit(w: VueWrapper) {
  await w.get('form').trigger('submit')
  await flushPromises()
}
it('guest does not call private APIs', async () => {
  const { w } = await setup(List, false)
  expect(w.text()).toContain('登录后继续')
  expect(experienceApi.list).not.toHaveBeenCalled()
})
it('create requires valid fields and explicit confirmation', async () => {
  const { w } = await setup()
  await submit(w)
  expect(experienceApi.create).not.toHaveBeenCalled()
  await fill(w)
  await submit(w)
  expect(experienceApi.create).toHaveBeenCalledWith(
    {
      title: item.title,
      categoryCode: 'TECHNOLOGY',
      roleText: '',
      resultText: '',
      startDate: null,
      endDate: null,
    },
    expect.any(String),
  )
  expect(w.text()).toContain('私有经历已保存')
  expect(w.find('form').exists()).toBe(false)
  expect(experienceApi.create).toHaveBeenCalledTimes(1)
})
it('uncertain save freezes and retries original key and body', async () => {
  vi.mocked(experienceApi.create).mockRejectedValueOnce(
    new ApiError(0, { code: 'NETWORK', message: '断网' }),
  )
  const { w } = await setup()
  await fill(w)
  await submit(w)
  const first = vi.mocked(experienceApi.create).mock.calls[0]
  expect(w.get('fieldset').attributes('disabled')).toBeDefined()
  await w
    .findAll('button')
    .find((b) => b.text() === '重试原保存')!
    .trigger('click')
  await flushPromises()
  expect(vi.mocked(experienceApi.create).mock.calls[1]).toEqual(first)
})
it('409 blocks another creation and preserves input', async () => {
  vi.mocked(experienceApi.create).mockRejectedValue(
    new ApiError(409, { code: 'CONFLICT', message: '冲突' }),
  )
  const { w } = await setup()
  await fill(w)
  await submit(w)
  expect(w.text()).toContain('避免重复创建')
  expect(w.get('#experience-title').element).toHaveProperty('value', item.title)
  await submit(w)
  expect(experienceApi.create).toHaveBeenCalledTimes(1)
})
it('identity change erases draft and ignores late create result', async () => {
  let resolve!: (v: typeof item) => void
  vi.mocked(experienceApi.create).mockReturnValue(new Promise((r) => (resolve = r)))
  const { w, session } = await setup()
  await fill(w)
  await w.get('form').trigger('submit')
  session.user = null
  await flushPromises()
  resolve(item)
  await flushPromises()
  expect(w.text()).not.toContain('私有经历已保存')
  expect(w.find('#experience-title').exists()).toBe(false)
})
it('empty list explains absence rather than zero experience', async () => {
  const { w } = await setup(List)
  expect(w.text()).toContain('列表为空不表示你没有参赛经验')
  expect(http.get).not.toHaveBeenCalled()
})
it('batches owner status by id, independent of response order', async () => {
  const other = { ...item, id: '22222222-2222-4222-8222-222222222222' }
  vi.mocked(experienceApi.list).mockResolvedValue({
    items: [item, other],
    page: 1,
    total: 2,
    size: 20,
  })
  vi.mocked(http.get).mockResolvedValueOnce({
    data: {
      data: [
        { id: other.id, version: 1, publiclyVisible: false, materialReview: 'PENDING' },
        { id: item.id, version: 1, publiclyVisible: true, materialReview: 'APPROVED' },
      ],
    },
  })
  const { w } = await setup(List)
  const rows = w.findAll('.resume-list li')
  expect(rows[0]!.text()).toContain('已公开所选字段')
  expect(rows[0]!.text()).toContain('本版材料审核通过')
  expect(rows[1]!.text()).toContain('当前未公开')
  expect(rows[1]!.text()).toContain('本版材料审核中')
  expect(http.get).toHaveBeenCalledTimes(2)
  expect(vi.mocked(http.get).mock.calls[1]![0]).toBe('/me/experiences/overview')
  expect(w.text()).toContain('概览暂未核对')
  const [url, config] = vi.mocked(http.get).mock.calls[0]!
  expect(url).toBe('/me/experiences/statuses')
  expect((config?.params as URLSearchParams).getAll('id')).toEqual([item.id, other.id])
})
it('shows only valid owner metrics, scoped links and current revision evidence', async () => {
  vi.mocked(experienceApi.list).mockResolvedValue({ items: [item], page: 1, total: 1, size: 20 })
  vi.mocked(http.get).mockResolvedValueOnce({
    data: { data: [{ id: item.id, version: 1, publiclyVisible: true, materialReview: 'NONE' }] },
  })
  vi.mocked(http.get).mockResolvedValueOnce({
    data: {
      data: {
        domains: [{ categoryCode: 'TECHNOLOGY', amount: 1 }],
        awards: 1,
        recentAwards: [{ experienceId: item.id, name: '合成荣誉', levelText: '', awardedOn: null }],
        published: { amount: 1, publicId: item.id },
      },
    },
  })
  const { w } = await setup(List)
  expect(w.get('.metrics').text()).toContain('奖项1')
  expect(w.get('aside').text()).toContain('合成荣誉')
  expect(w.find('a[href="/resumes/' + item.id + '"]').exists()).toBe(true)
  expect(
    w.find('a[href="/account/experiences/' + item.id + '/revisions/1/evidence"]').exists(),
  ).toBe(true)
})
it.each([
  { version: 2 },
  { id: 'other' },
  { publiclyVisible: 'false' },
  { materialReview: 'unknown' },
])('does not label a stale or invalid result %j', async (override) => {
  vi.mocked(http.get).mockResolvedValueOnce({
    data: {
      data: [
        { id: item.id, version: 1, publiclyVisible: true, materialReview: 'APPROVED', ...override },
      ],
    },
  })
  const { w } = await setup(Detail)
  expect(w.text()).toContain('状态暂未核对')
  expect(w.text()).not.toContain('材料审核通过')
  await w.get('button.text-link').trigger('click')
  await flushPromises()
  expect(w.text()).toContain('已公开所选字段')
})
it('status lookup authorization failure also hides experience content', async () => {
  vi.mocked(http.get).mockRejectedValueOnce(
    new ApiError(401, { code: 'DENIED', message: '未登录' }),
  )
  const { w } = await setup(Detail)
  expect(w.text()).not.toContain(item.title)
})
it('detail renders text safely and clears on session change', async () => {
  vi.mocked(experienceApi.detail).mockResolvedValue({
    ...item,
    resultText: '<img src=x onerror=alert(1)>',
  })
  const { w, session } = await setup(Detail)
  expect(w.text()).toContain('<img src=x')
  expect(w.find('img').exists()).toBe(false)
  session.user = null
  await flushPromises()
  expect(w.text()).not.toContain('<img src=x')
})
it.each([401, 403, 404])('detail %s hides private content', async (status) => {
  vi.mocked(experienceApi.detail).mockRejectedValue(
    new ApiError(status, { code: 'DENIED', message: '不可读取' }),
  )
  const { w } = await setup(Detail)
  expect(w.text()).not.toContain(item.title)
  expect(w.find('article').exists()).toBe(false)
})
it('list page failure exposes retry without private rows', async () => {
  vi.mocked(experienceApi.list).mockRejectedValue(
    new ApiError(500, { code: 'FAILED', message: '读取失败' }),
  )
  const { w } = await setup(List)
  expect(w.text()).toContain('暂时无法读取资料')
  expect(w.find('.resume-list').exists()).toBe(false)
  expect(w.text()).toContain('重新加载')
})
it('list pagination fetches current page and clears old rows on loading', async () => {
  vi.mocked(experienceApi.list).mockResolvedValue({ items: [item], total: 21, page: 1, size: 20 })
  const { w } = await setup(List)
  vi.mocked(experienceApi.list).mockResolvedValue({ items: [item], total: 21, page: 2, size: 20 })
  await w
    .findAll('button')
    .find((b) => b.text() === '下一页')!
    .trigger('click')
  await flushPromises()
  expect(experienceApi.list).toHaveBeenLastCalledWith(2)
  expect(w.text()).toContain('第 2 页')
})
it('late list read cannot reveal previous account content', async () => {
  let resolve!: (v: Awaited<ReturnType<typeof experienceApi.list>>) => void
  vi.mocked(experienceApi.list).mockReturnValue(new Promise((r) => (resolve = r)))
  const { w, session } = await setup(List)
  expect(w.find('[aria-label="正在读取资料"]').exists()).toBe(true)
  session.user = null
  await flushPromises()
  resolve({ items: [item], total: 1, page: 1, size: 20 })
  await flushPromises()
  expect(w.text()).not.toContain(item.title)
})
