import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { flushPromises, mount } from '@vue/test-utils'
import type { Component } from 'vue'
import { ApiError } from '../../../api/http'
import { useSessionStore } from '../../../stores/session'
import type { UserProfile } from '../../auth/types'
import { leadApi } from './api'
import LeadListPage from './LeadListPage.vue'
import LeadDetailPage from './LeadDetailPage.vue'
import type { LeadDetail } from './types'
vi.mock('./api', () => ({
  leadApi: { list: vi.fn(), detail: vi.fn(), create: vi.fn(), claim: vi.fn(), decide: vi.fn() },
}))
const profile: UserProfile = {
  id: '1',
  email: 'lead-ui@example.test',
  nickname: '线索界面测试',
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
const detail: LeadDetail = {
  id: '11',
  sourceUrl: 'https://example.com/lead',
  sourceHost: 'example.com',
  note: '<img src=x onerror=alert(1)>私有说明',
  status: 'IN_REVIEW',
  version: 2,
  resolutionNote: null,
  resolvedScopeId: null,
  resolvedAvailable: false,
  createdAt: '2026-11-10T10:00:00Z',
  claimedAt: '2026-11-10T10:01:00Z',
  resolvedAt: null,
  events: [{ action: 'SUBMITTED', version: 1, createdAt: '2026-11-10T10:00:00Z' }],
}
const receipt = { id: '11', version: 3, status: 'REJECTED' as const }
function deferred<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((done) => {
    resolve = done
  })
  return { promise, resolve }
}
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(leadApi.list).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  vi.mocked(leadApi.detail).mockResolvedValue(structuredClone(detail))
  vi.mocked(leadApi.create).mockResolvedValue({ id: '11', version: 1, status: 'SUBMITTED' })
  vi.mocked(leadApi.claim).mockResolvedValue({ id: '11', version: 2, status: 'IN_REVIEW' })
  vi.mocked(leadApi.decide).mockResolvedValue(receipt)
})
async function setup(
  component: Component,
  review = false,
  role: string | null = 'USER',
  path = '/account/competition-leads',
) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (role) session.user = { ...profile, roles: [role] }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/account/competition-leads', component },
      { path: '/admin/competition-leads', component },
      { path: '/account/competition-leads/:id', component },
      { path: '/admin/competition-leads/:id', component },
      { path: '/admin/competition-submissions', component },
      { path: '/competitions/:id', component },
      { path: '/login', component },
    ],
  })
  await router.push(path)
  await router.isReady()
  const wrapper = mount(component, { props: { review }, global: { plugins: [pinia, router] } })
  await flushPromises()
  return { wrapper, router, session }
}
describe('private lead lifecycle pages', () => {
  it('requires login without reading private records', async () => {
    const { wrapper } = await setup(LeadListPage, false, null)
    expect(wrapper.text()).toContain('登录后继续')
    expect(leadApi.list).not.toHaveBeenCalled()
    expect(wrapper.find('form').exists()).toBe(false)
  })
  it('blocks ordinary users from reviewer reads', async () => {
    const { wrapper } = await setup(LeadListPage, true)
    expect(wrapper.text()).toContain('没有此页面的操作权限')
    expect(leadApi.list).not.toHaveBeenCalled()
  })
  it('shows the empty owner list and preserves uncertain create input and key', async () => {
    vi.mocked(leadApi.create).mockRejectedValueOnce(
      new ApiError(503, { code: 'UNAVAILABLE', message: '暂不可用' }),
    )
    const { wrapper, router } = await setup(LeadListPage)
    expect(wrapper.text()).toContain('暂无赛事线索')
    await wrapper.get('#lead-source').setValue('https://example.com/notice')
    await wrapper.get('#lead-note').setValue('非真实测试线索')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('暂不可用')
    expect((wrapper.get('#lead-note').element as HTMLTextAreaElement).value).toBe('非真实测试线索')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(leadApi.create).toHaveBeenCalledTimes(2)
    expect(vi.mocked(leadApi.create).mock.calls[0]![1]).toBe(
      vi.mocked(leadApi.create).mock.calls[1]![1],
    )
    expect(router.currentRoute.value.path).toBe('/account/competition-leads/11')
  })
  it('ignores a create result after identity changes and clears the form', async () => {
    const pending = deferred<typeof receipt>()
    vi.mocked(leadApi.create).mockReturnValue(pending.promise)
    const { wrapper, session, router } = await setup(LeadListPage)
    await wrapper.get('#lead-source').setValue('https://example.com/notice')
    await wrapper.get('#lead-note').setValue('旧身份的说明')
    await wrapper.get('form').trigger('submit')
    session.user = { ...profile, id: '2' }
    session.authGeneration++
    await flushPromises()
    pending.resolve(receipt)
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/account/competition-leads')
    expect(wrapper.text()).not.toContain('旧身份的说明')
    expect((wrapper.get('#lead-note').element as HTMLTextAreaElement).value).toBe('')
  })
  it('renders a source and submitted HTML as text, with no external anchor', async () => {
    const { wrapper } = await setup(LeadDetailPage, false, 'USER', '/account/competition-leads/11')
    expect(wrapper.text()).toContain(detail.note)
    expect(wrapper.find('img').exists()).toBe(false)
    expect(wrapper.find('a[href^="https:"]').exists()).toBe(false)
    expect(wrapper.find('form').exists()).toBe(false)
  })
  it('retains the resolution but hides a suspended association', async () => {
    vi.mocked(leadApi.detail).mockResolvedValue({
      ...detail,
      status: 'RESOLVED',
      resolutionNote: '之前关联的处理说明',
    })
    const { wrapper } = await setup(LeadDetailPage, false, 'USER', '/account/competition-leads/11')
    expect(wrapper.text()).toContain('关联赛事当前不可公开查看')
    expect(wrapper.text()).toContain('之前关联的处理说明')
    expect(wrapper.find('a[href^="/competitions/"]').exists()).toBe(false)
  })
  it('links an available association to the internal public detail only', async () => {
    vi.mocked(leadApi.detail).mockResolvedValue({
      ...detail,
      status: 'RESOLVED',
      resolvedAvailable: true,
      resolvedScopeId: '22',
    })
    const { wrapper } = await setup(LeadDetailPage, false, 'USER', '/account/competition-leads/11')
    expect(wrapper.get('a[href="/competitions/22"]').text()).toContain('查看关联')
  })
  it('claims from the minimal reviewer queue and navigates to its detail', async () => {
    vi.mocked(leadApi.list).mockResolvedValue({
      items: [
        {
          id: '11',
          sourceHost: 'example.com',
          status: 'SUBMITTED',
          version: 1,
          createdAt: detail.createdAt,
          assignedToMe: false,
        },
      ],
      page: 1,
      size: 20,
      total: 1,
    })
    const { wrapper, router } = await setup(
      LeadListPage,
      true,
      'MODERATOR',
      '/admin/competition-leads',
    )
    await wrapper.get('.notification-list button').trigger('click')
    await flushPromises()
    expect(leadApi.claim).toHaveBeenCalledWith('11', 1, expect.any(String))
    expect(router.currentRoute.value.path).toBe('/admin/competition-leads/11')
  })
  it('disables conflicting writes until the latest state is read', async () => {
    vi.mocked(leadApi.decide).mockRejectedValue(
      new ApiError(409, { code: 'LEAD_VERSION_CONFLICT', message: '版本变化' }),
    )
    const { wrapper } = await setup(
      LeadDetailPage,
      true,
      'MODERATOR',
      '/admin/competition-leads/11',
    )
    await wrapper.get('#lead-resolution').setValue('测试原因')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('版本变化')
    expect(wrapper.get('fieldset').attributes('disabled')).toBeDefined()
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(leadApi.decide).toHaveBeenCalledTimes(1)
    await wrapper.get('.page-title-row button').trigger('click')
    await flushPromises()
    expect(wrapper.get('fieldset').attributes('disabled')).toBeUndefined()
  })
  it('does not resubmit a saved decision when the follow-up read fails', async () => {
    const { wrapper } = await setup(
      LeadDetailPage,
      true,
      'MODERATOR',
      '/admin/competition-leads/11',
    )
    vi.mocked(leadApi.detail).mockRejectedValue(
      new ApiError(503, { code: 'UNAVAILABLE', message: '读取失败' }),
    )
    await wrapper.get('#lead-resolution').setValue('测试原因')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('处理已保存，但最新状态未能读取')
    expect(wrapper.find('form').exists()).toBe(false)
    expect(leadApi.decide).toHaveBeenCalledTimes(1)
  })
  it('ignores a late detail from a prior identity', async () => {
    const pending = deferred<LeadDetail>()
    vi.mocked(leadApi.detail).mockReturnValueOnce(pending.promise)
    const { wrapper, session } = await setup(
      LeadDetailPage,
      false,
      'USER',
      '/account/competition-leads/11',
    )
    vi.mocked(leadApi.detail).mockResolvedValue({ ...detail, note: '新身份允许的资料' })
    session.user = { ...profile, id: '2' }
    session.authGeneration++
    await flushPromises()
    pending.resolve(detail)
    await flushPromises()
    expect(wrapper.text()).toContain('新身份允许的资料')
    expect(wrapper.text()).not.toContain(detail.note)
  })
  it('shows a failed read and supports explicit retry', async () => {
    vi.mocked(leadApi.list).mockRejectedValueOnce(
      new ApiError(503, { code: 'UNAVAILABLE', message: '列表读取失败' }),
    )
    const { wrapper } = await setup(LeadListPage)
    expect(wrapper.text()).toContain('列表读取失败')
    await wrapper
      .findAll('button')
      .find((button) => button.text() === '重新加载')!
      .trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('暂无赛事线索')
  })
})
