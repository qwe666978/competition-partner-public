import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { flushPromises, mount } from '@vue/test-utils'
import { ApiError } from '../../../api/http'
import { useSessionStore } from '../../../stores/session'
import type { UserProfile } from '../../auth/types'
import DraftEditorPage from './DraftEditorPage.vue'
import DraftListPage from './DraftListPage.vue'
import { draftApi } from './api'
import type { CompetitionDraft } from './types'
vi.mock('../publication/appealApi', () => ({
  appealApi: {
    list: vi.fn(async () => ({
      items: [],
      page: 1,
      size: 20,
      total: 0,
      publicationStatus: 'UNPUBLISHED',
      publicationVersion: 0,
      canSubmit: false,
    })),
  },
}))
vi.mock('../publication/api', () => ({
  publicationApi: { ownerHistory: vi.fn(async () => ({ items: [], page: 1, size: 20, total: 0 })) },
}))
import { emptyContent } from './validation'

vi.mock('./api', () => ({
  draftApi: { categories: vi.fn(), list: vi.fn(), read: vi.fn(), create: vi.fn(), update: vi.fn() },
}))
const profile: UserProfile = {
  id: '1',
  email: 'draft-ui@example.test',
  nickname: '草稿界面测试',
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
const draft: CompetitionDraft = {
  id: '11',
  revisionId: '111',
  revisionNo: 1,
  reviewNote: null,
  submittedAt: null,
  version: 2,
  reviewStatus: 'DRAFT',
  publicationStatus: 'UNPUBLISHED',
  identity: {
    seriesId: '21',
    eventId: '31',
    seriesName: '测试系列',
    organizer: '测试主办方',
    editionCode: '2026',
    editionName: '2026届',
    scopeCode: 'MAIN',
    scopeName: null,
  },
  content: {
    ...emptyContent(),
    title: '服务器测试草稿',
    categoryCode: 'TECHNOLOGY',
    announcementUrl: 'https://example.com/notice',
  },
  announcementHost: 'example.com',
  registrationHost: null,
  sourceVerifiedAt: null,
  updatedAt: '2026-11-05T00:00:00Z',
}
function deferred<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((done) => (resolve = done))
  return { promise, resolve }
}
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(draftApi.categories).mockResolvedValue([{ code: 'TECHNOLOGY', name: '科技创新' }])
  vi.mocked(draftApi.read).mockResolvedValue(structuredClone(draft))
  vi.mocked(draftApi.list).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  vi.mocked(draftApi.update).mockResolvedValue({ ...structuredClone(draft), version: 3 })
  vi.mocked(draftApi.create).mockResolvedValue(structuredClone(draft))
})
async function setup(path = '/account/competition-drafts/11', loggedIn = true) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (loggedIn) session.user = { ...profile }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/account/competition-drafts', name: 'competition-drafts', component: DraftListPage },
      {
        path: '/account/competition-drafts/new',
        name: 'competition-draft-new',
        component: DraftEditorPage,
      },
      {
        path: '/account/competition-drafts/:id',
        name: 'competition-draft-edit',
        component: DraftEditorPage,
      },
      { path: '/account', component: { template: '<p>个人中心</p>' } },
      { path: '/login', component: { template: '<p>登录</p>' } },
    ],
  })
  await router.push(path)
  const wrapper = mount(path === '/account/competition-drafts' ? DraftListPage : DraftEditorPage, {
    global: { plugins: [pinia, router] },
  })
  await flushPromises()
  return { wrapper, session, router }
}
describe('private competition draft pages', () => {
  it('keeps guests outside the editor and never requests another user draft', async () => {
    const { wrapper } = await setup(undefined, false)
    expect(wrapper.text()).toContain('登录后管理赛事草稿')
    expect(draftApi.read).not.toHaveBeenCalled()
    expect(draftApi.categories).not.toHaveBeenCalled()
  })
  it('recovers from a failed read and keeps stored source URLs non-clickable', async () => {
    vi.mocked(draftApi.read).mockRejectedValueOnce(
      new ApiError(503, { code: 'UNAVAILABLE', message: '测试服务暂不可用' }),
    )
    const { wrapper } = await setup()
    expect(wrapper.text()).toContain('测试服务暂不可用')
    await wrapper.get('button').trigger('click')
    await flushPromises()
    expect(wrapper.get('#draft-title').element).toHaveProperty('value', '服务器测试草稿')
    expect(wrapper.text()).toContain('已保存公告域名：example.com')
    expect(wrapper.find('a[href="https://example.com/notice"]').exists()).toBe(false)
    expect(wrapper.text()).toContain('平台核验时间：未核验')
  })
  it('shows a non-disclosing missing-draft page', async () => {
    vi.mocked(draftApi.read).mockRejectedValueOnce(
      new ApiError(404, { code: 'NOT_FOUND', message: '未找到该资源' }),
    )
    const { wrapper } = await setup()
    expect(wrapper.text()).toContain('未找到这份草稿')
    expect(wrapper.find('form').exists()).toBe(false)
  })
  it('retains unsaved input after 409 and only replaces it after explicit server reload', async () => {
    vi.mocked(draftApi.update).mockRejectedValueOnce(
      new ApiError(409, { code: 'DRAFT_VERSION_CONFLICT', message: '版本冲突' }),
    )
    const { wrapper } = await setup()
    await wrapper.get('#draft-title').setValue('尚未保存的本页标题')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('本页输入已保留')
    expect(wrapper.get('#draft-title').element).toHaveProperty('value', '尚未保存的本页标题')
    expect(wrapper.get('#draft-title').attributes('disabled')).toBeUndefined()
    expect(wrapper.find('button[type="submit"]').attributes('disabled')).toBeDefined()
    expect(draftApi.update).toHaveBeenCalledWith(
      '11',
      2,
      expect.objectContaining({ title: '尚未保存的本页标题' }),
    )
    vi.mocked(draftApi.read).mockResolvedValue({
      ...structuredClone(draft),
      version: 3,
      content: { ...draft.content, title: '服务器较新版本' },
    })
    await wrapper
      .findAll('button')
      .find((button) => button.text().includes('读取服务器版本'))!
      .trigger('click')
    await flushPromises()
    expect(wrapper.get('#draft-title').element).toHaveProperty('value', '服务器较新版本')
    expect(wrapper.find('button[type="submit"]').attributes('disabled')).toBeUndefined()
  })
  it('preserves a form when server validation rejects it and accepts only server success', async () => {
    vi.mocked(draftApi.update).mockRejectedValueOnce(
      new ApiError(400, { code: 'VALIDATION_ERROR', message: '链接目标不支持' }),
    )
    const { wrapper } = await setup()
    await wrapper.get('#draft-title').setValue('保留当前输入')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('链接目标不支持')
    expect(wrapper.get('#draft-title').element).toHaveProperty('value', '保留当前输入')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('草稿已保存：当前修订尚未提交审核。')
    expect(wrapper.get('#draft-title').element).toHaveProperty('value', '服务器测试草稿')
  })
  it('discards an old read after the same user logs in again', async () => {
    const delayed = deferred<CompetitionDraft>()
    vi.mocked(draftApi.read).mockReturnValueOnce(delayed.promise)
    const { wrapper, session } = await setup()
    session.authGeneration++
    await flushPromises()
    expect(wrapper.get('#draft-title').element).toHaveProperty('value', '服务器测试草稿')
    delayed.resolve({
      ...structuredClone(draft),
      content: { ...draft.content, title: '旧登录迟到结果' },
    })
    await flushPromises()
    expect(wrapper.get('#draft-title').element).toHaveProperty('value', '服务器测试草稿')
  })
  it('does not fill another user form from a late save', async () => {
    const delayed = deferred<CompetitionDraft>()
    vi.mocked(draftApi.update).mockReturnValueOnce(delayed.promise)
    const { wrapper, session } = await setup()
    await wrapper.get('#draft-title').setValue('旧账号保存中')
    await wrapper.get('form').trigger('submit')
    vi.mocked(draftApi.read).mockResolvedValue({
      ...structuredClone(draft),
      content: { ...draft.content, title: '新账号自己的标题' },
    })
    session.user = { ...profile, id: '2' }
    await flushPromises()
    delayed.resolve({
      ...structuredClone(draft),
      content: { ...draft.content, title: '旧账号保存的迟到响应' },
    })
    await flushPromises()
    expect(wrapper.get('#draft-title').element).toHaveProperty('value', '新账号自己的标题')
    expect(wrapper.text()).not.toContain('草稿已保存：当前修订尚未提交审核。')
  })
  it('renders an empty list and requests the next page only through pagination', async () => {
    const { wrapper } = await setup('/account/competition-drafts')
    expect(wrapper.text()).toContain('还没有赛事草稿')
    const item = {
      id: draft.id,
      revisionId: draft.revisionId,
      revisionNo: draft.revisionNo,
      version: 2,
      title: draft.content.title,
      seriesName: draft.identity.seriesName,
      editionName: draft.identity.editionName,
      scopeName: null,
      categoryCode: 'TECHNOLOGY',
      reviewStatus: 'DRAFT',
      publicationStatus: 'UNPUBLISHED',
      updatedAt: draft.updatedAt,
    }
    vi.mocked(draftApi.list)
      .mockResolvedValueOnce({ items: [item], page: 1, size: 20, total: 21 })
      .mockResolvedValueOnce({ items: [item], page: 2, size: 20, total: 21 })
    // A new authenticated identity initiates a fresh private list load.
    const session = useSessionStore()
    session.authGeneration++
    await flushPromises()
    expect(wrapper.text()).toContain('服务器测试草稿')
    await wrapper
      .findAll('button')
      .find((button) => button.text() === '下一页')!
      .trigger('click')
    await flushPromises()
    expect(draftApi.list).toHaveBeenLastCalledWith(2)
    expect(wrapper.text()).toContain('第2页')
  })
})
