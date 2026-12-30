import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent } from 'vue'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { flushPromises, mount } from '@vue/test-utils'
import type { Component } from 'vue'
import { ApiError } from '../../../api/http'
import { useSessionStore } from '../../../stores/session'
import type { UserProfile } from '../../auth/types'
import type { CompetitionDraft } from '../drafts/types'
import { emptyContent } from '../drafts/validation'
import { draftApi } from '../drafts/api'
import DraftEditorPage from '../drafts/DraftEditorPage.vue'
import { moderationApi } from './api'
import OwnerReviewActions from './OwnerReviewActions.vue'
import ReviewDecisionForm from './ReviewDecisionForm.vue'
import ReviewQueuePage from './ReviewQueuePage.vue'
import ReviewDetailPage from './ReviewDetailPage.vue'
import NotificationsPage from './NotificationsPage.vue'
import PublicCompetitionDetailPage from './PublicCompetitionDetailPage.vue'
import { usePageRead } from './usePageRead'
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

vi.mock('./api', () => ({
  moderationApi: {
    ownerAction: vi.fn(),
    queue: vi.fn(),
    claim: vi.fn(),
    detail: vi.fn(),
    decide: vi.fn(),
    publicList: vi.fn(),
    publicDetail: vi.fn(),
    notifications: vi.fn(),
    markRead: vi.fn(),
    markThrough: vi.fn(),
  },
}))
vi.mock('../drafts/api', () => ({
  draftApi: { categories: vi.fn(), read: vi.fn(), list: vi.fn(), create: vi.fn(), update: vi.fn() },
}))
const profile: UserProfile = {
  id: '1',
  email: 'moderation-ui@example.test',
  nickname: '审核界面测试',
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
    editionName: '2026测试届',
    scopeCode: 'MAIN',
    scopeName: null,
  },
  content: {
    ...emptyContent(),
    title: '测试草稿',
    categoryCode: 'TECHNOLOGY',
    summary: '测试简介',
    eligibilityText: '测试资格原文',
    entryMode: 'INDIVIDUAL',
    minMembers: 1,
    maxMembers: 1,
    locationMode: 'ONLINE',
    announcementUrl: 'https://example.com/test-notice',
  },
  announcementHost: 'example.com',
  registrationHost: null,
  sourceVerifiedAt: null,
  updatedAt: '2026-11-05T00:00:00Z',
}
const result = {
  id: '11',
  revisionId: '111',
  revisionNo: 1,
  version: 3,
  reviewStatus: 'PENDING',
  publicationStatus: 'UNPUBLISHED',
}
const checks = {
  sourceChecked: true,
  eligibilityChecked: true,
  rulesAndDatesChecked: true,
  domainsChecked: true,
  duplicatesChecked: true,
}
const notification = {
  id: '91',
  kind: 'COMPETITION_SUBMITTED',
  title: '测试提交通知',
  body: '内容属于当前收件人',
  targetPath: '/account/competition-drafts/11',
  readAt: null,
  createdAt: '2026-11-05T00:00:00Z',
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
  vi.mocked(moderationApi.ownerAction).mockResolvedValue(result)
  vi.mocked(moderationApi.queue).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  vi.mocked(moderationApi.detail).mockResolvedValue({
    draft: { ...structuredClone(draft), reviewStatus: 'PENDING' },
    assignedToMe: true,
    events: [],
  })
  vi.mocked(moderationApi.decide).mockResolvedValue({
    ...result,
    reviewStatus: 'APPROVED',
    publicationStatus: 'PUBLISHED',
  })
  vi.mocked(moderationApi.notifications).mockResolvedValue({
    items: [notification],
    page: 1,
    size: 20,
    total: 1,
    unreadCount: 1,
  })
  vi.mocked(moderationApi.markRead).mockResolvedValue({ id: '91', readAt: '2026-11-05T01:00:00Z' })
  vi.mocked(moderationApi.publicDetail).mockResolvedValue({
    id: '11',
    revisionId: '111',
    revisionNo: 1,
    identity: draft.identity,
    content: draft.content,
    announcementHost: 'example.com',
    registrationHost: null,
    sourceVerifiedAt: '2026-11-05T00:00:00Z',
    registrationStatus: 'UNKNOWN',
    evaluatedAt: '2026-11-05T00:00:00Z',
    links: [],
  })
})
it('only team competitions link to public recruitment without forcing individual teams', async () => {
  const original = await moderationApi.publicDetail('11')
  for (const entryMode of ['TEAM', 'INDIVIDUAL'] as const) {
    vi.mocked(moderationApi.publicDetail).mockResolvedValue({
      ...original,
      content: { ...original.content, entryMode },
    })
    const { wrapper } = await setup(PublicCompetitionDetailPage, '/competitions/11', null)
    const links = wrapper.findAll('a').filter((a) => a.text() === '查看队伍招募')
    expect(links).toHaveLength(entryMode === 'TEAM' ? 1 : 0)
    expect(wrapper.find('a[href$="/create-team"]').exists()).toBe(false)
    expect(wrapper.find('.creation-unavailable button:disabled').exists()).toBe(
      entryMode === 'TEAM',
    )
    expect(wrapper.find('.event-recommendations').exists()).toBe(false)
    if (entryMode === 'TEAM') expect(links[0]!.attributes('href')).toBe('/competitions/11/teams')
    wrapper.unmount()
  }
})
async function setup(
  component: Component,
  path = '/account/competition-drafts/11',
  role: string | null = 'USER',
  props: Record<string, unknown> = {},
) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (role) session.user = { ...profile, roles: [role] }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/account/competition-drafts', component: { template: '<p>我的草稿</p>' } },
      { path: '/account/competition-drafts/:id', component },
      { path: '/admin/competition-submissions/:revisionId', component },
      { path: '/admin/competition-submissions', component },
      { path: '/notifications', component },
      { path: '/account/reminders', component },
      { path: '/account/teams/:id/received-reviews/:target/appeal/decision', component },
      { path: '/account/teams/:id/reviews/:target/appeal-decision', component },
      { path: '/competitions/:id', component },
      { path: '/competitions', component: { template: '<p>公开赛事</p>' } },
      { path: '/login', component: { template: '<p>登录</p>' } },
      { path: '/', component: { template: '<p>首页</p>' } },
    ],
  })
  await router.push(path)
  const wrapper = mount(component, { props, global: { plugins: [pinia, router] } })
  await flushPromises()
  return { wrapper, session, router }
}
async function click(wrapper: ReturnType<typeof mount>, text: string) {
  const button = wrapper.findAll('button').find((item) => item.text() === text)
  expect(button, `Missing button ${text}`).toBeDefined()
  await button!.trigger('click')
  await flushPromises()
}

describe('moderation and notification pages', () => {
  it('never reads the queue for guests or normal users', async () => {
    const guest = await setup(ReviewQueuePage, '/admin/competition-submissions', null)
    expect(guest.wrapper.text()).toContain('登录后继续')
    expect(moderationApi.queue).not.toHaveBeenCalled()
    guest.wrapper.unmount()
    const user = await setup(ReviewQueuePage, '/admin/competition-submissions')
    expect(user.wrapper.text()).toContain('没有此页面的操作权限')
    expect(moderationApi.queue).not.toHaveBeenCalled()
  })

  it('clears a pending claim and private content when reviewer permission changes', async () => {
    const pending = deferred<typeof result>()
    vi.mocked(moderationApi.claim).mockReturnValueOnce(pending.promise)
    vi.mocked(moderationApi.queue).mockResolvedValue({
      items: [
        {
          id: '11',
          revisionId: '111',
          revisionNo: 1,
          version: 2,
          title: '测试待审条目',
          categoryCode: 'TECHNOLOGY',
          submittedAt: '2026-11-05T00:00:00Z',
          assignedToMe: false,
        },
      ],
      page: 1,
      size: 20,
      total: 1,
    })
    const { wrapper, session, router } = await setup(
      ReviewQueuePage,
      '/admin/competition-submissions',
      'MODERATOR',
    )
    await click(wrapper, '领取审核')
    session.user!.roles = ['USER']
    await flushPromises()
    expect(wrapper.text()).toContain('没有此页面的操作权限')
    expect(wrapper.text()).not.toContain('测试待审条目')
    session.user!.roles = ['MODERATOR']
    await flushPromises()
    expect(
      wrapper
        .findAll('button')
        .find((button) => button.text() === '领取审核')!
        .attributes('disabled'),
    ).toBeUndefined()
    pending.resolve(result)
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/admin/competition-submissions')
  })

  it('shows the actual login boundary for notifications and makes no private request', async () => {
    const { wrapper } = await setup(NotificationsPage, '/notifications', null)
    expect(wrapper.text()).toContain('登录后继续')
    expect(wrapper.text()).not.toContain('暂无通知')
    expect(moderationApi.notifications).not.toHaveBeenCalled()
  })

  it('requires every manual check and trims an explicit rejection reason', async () => {
    const { wrapper } = await setup(ReviewDecisionForm, '/', 'MODERATOR', {
      version: 2,
      disabled: false,
      busy: false,
    })
    const approve = () =>
      wrapper.findAll('button').find((button) => button.text() === '通过审核并公开')!
    expect(approve().attributes('disabled')).toBeDefined()
    for (const box of wrapper.findAll('input[type=checkbox]')) await box.setValue(true)
    expect(approve().attributes('disabled')).toBeUndefined()
    await click(wrapper, '通过审核并公开')
    expect(wrapper.emitted('approve')).toEqual([[checks]])
    await wrapper.get('textarea').setValue('  需要补充官方来源  ')
    await click(wrapper, '驳回此版本')
    expect(wrapper.emitted('reject')).toEqual([['需要补充官方来源']])
    await wrapper.setProps({ version: 3 })
    expect(approve().attributes('disabled')).toBeDefined()
    expect((wrapper.get('textarea').element as HTMLTextAreaElement).value).toBe('')
  })

  it('keeps the same key when the owner explicitly retries an uncertain write', async () => {
    vi.mocked(moderationApi.ownerAction).mockRejectedValueOnce(
      new ApiError(0, { code: 'NETWORK_ERROR', message: '网络中断' }),
    )
    const { wrapper } = await setup(OwnerReviewActions, '/', 'USER', {
      draft,
      disabled: false,
      dirty: false,
    })
    await click(wrapper, '提交审核')
    expect(wrapper.text()).toContain('网络中断')
    expect(moderationApi.ownerAction).toHaveBeenCalledTimes(1)
    await click(wrapper, '提交审核')
    expect(moderationApi.ownerAction).toHaveBeenCalledTimes(2)
    expect(vi.mocked(moderationApi.ownerAction).mock.calls[0]![3]).toBe(
      vi.mocked(moderationApi.ownerAction).mock.calls[1]![3],
    )
    expect(wrapper.emitted('changed')).toHaveLength(1)
  })

  it('reads current server state after submission and leaves submitted content locked', async () => {
    vi.mocked(draftApi.read)
      .mockResolvedValueOnce(structuredClone(draft))
      .mockResolvedValueOnce({ ...structuredClone(draft), version: 3, reviewStatus: 'PENDING' })
    const { wrapper } = await setup(DraftEditorPage)
    await click(wrapper, '提交审核')
    expect(moderationApi.ownerAction).toHaveBeenCalledWith('11', 'submit', 2, expect.any(String))
    expect(draftApi.read).toHaveBeenCalledTimes(2)
    expect(wrapper.text()).toContain('待审核')
    expect(
      (wrapper.get('#draft-title').element.closest('fieldset') as HTMLFieldSetElement).disabled,
    ).toBe(true)
    expect(wrapper.text()).toContain('撤回审核')
  })

  it('unlocks a newly copied revision after its state-action child was unmounted by loading', async () => {
    vi.mocked(draftApi.read)
      .mockResolvedValueOnce({
        ...structuredClone(draft),
        reviewStatus: 'APPROVED',
        publicationStatus: 'PUBLISHED',
      })
      .mockResolvedValueOnce({
        ...structuredClone(draft),
        revisionId: '112',
        revisionNo: 2,
        version: 4,
        publicationStatus: 'PUBLISHED',
      })
    const { wrapper } = await setup(DraftEditorPage)
    await click(wrapper, '创建新修订')
    expect(moderationApi.ownerAction).toHaveBeenCalledWith('11', 'revisions', 2, expect.any(String))
    expect(wrapper.text()).toContain('第2版')
    expect(wrapper.text()).toContain('当前修订仍未公开，赛事展示的是旧已审版')
    expect(
      (wrapper.get('#draft-title').element.closest('fieldset') as HTMLFieldSetElement).disabled,
    ).toBe(false)
    expect(
      wrapper
        .findAll('button')
        .find((button) => button.text() === '保存草稿')!
        .attributes('disabled'),
    ).toBeUndefined()
  })

  it('keeps old owner errors and responses from changing a new login', async () => {
    const pending = deferred<typeof result>()
    vi.mocked(moderationApi.ownerAction).mockReturnValueOnce(pending.promise)
    const { wrapper, session } = await setup(OwnerReviewActions, '/', 'USER', {
      draft,
      disabled: false,
      dirty: false,
    })
    await click(wrapper, '提交审核')
    session.authGeneration++
    await flushPromises()
    pending.resolve(result)
    await flushPromises()
    expect(wrapper.emitted('changed')).toBeUndefined()
    expect(wrapper.text()).not.toContain('网络中断')
  })

  it('keeps the reviewer form on a conflict until the user reloads', async () => {
    vi.mocked(moderationApi.decide).mockRejectedValueOnce(
      new ApiError(409, { code: 'DRAFT_VERSION_CONFLICT', message: '版本已变化' }),
    )
    const { wrapper } = await setup(
      ReviewDetailPage,
      '/admin/competition-submissions/111',
      'MODERATOR',
    )
    await wrapper.get('#review-reason').setValue('需要补充来源')
    await click(wrapper, '驳回此版本')
    expect(wrapper.text()).toContain('处理状态已变化')
    expect((wrapper.get('#review-reason').element as HTMLTextAreaElement).value).toBe(
      '需要补充来源',
    )
    expect(
      wrapper
        .findAll('button')
        .find((button) => button.text() === '驳回此版本')!
        .attributes('disabled'),
    ).toBeDefined()
    await click(wrapper, '读取服务器状态')
    expect((wrapper.get('#review-reason').element as HTMLTextAreaElement).value).toBe('')
  })

  it('shows a stable successful approval and replaces the decision form with history', async () => {
    const pending = {
      draft: { ...structuredClone(draft), reviewStatus: 'PENDING' },
      assignedToMe: true,
      events: [],
    }
    vi.mocked(moderationApi.detail)
      .mockResolvedValueOnce(pending)
      .mockResolvedValueOnce({
        ...pending,
        draft: {
          ...pending.draft,
          version: 3,
          reviewStatus: 'APPROVED',
          publicationStatus: 'PUBLISHED',
        },
      })
    const { wrapper } = await setup(
      ReviewDetailPage,
      '/admin/competition-submissions/111',
      'MODERATOR',
    )
    for (const box of wrapper.findAll('input[type=checkbox]')) await box.setValue(true)
    await click(wrapper, '通过审核并公开')
    expect(moderationApi.detail).toHaveBeenCalledTimes(2)
    expect(wrapper.get('.el-alert--success').text()).toContain('本版本已通过平台审核并公开')
    expect(wrapper.text()).not.toContain('正在读取')
    expect(wrapper.findComponent(ReviewDecisionForm).exists()).toBe(false)
    expect(wrapper.find('#review-reason').exists()).toBe(false)
    expect(wrapper.text()).toContain('此版本已处理')
  })

  it('keeps a confirmed write distinct from a failed refresh and permits read-only recovery', async () => {
    const pending = {
      draft: { ...structuredClone(draft), reviewStatus: 'PENDING' },
      assignedToMe: true,
      events: [],
    }
    vi.mocked(moderationApi.detail)
      .mockResolvedValueOnce(pending)
      .mockRejectedValueOnce(new ApiError(0, { code: 'NETWORK_ERROR', message: '读取连接中断' }))
      .mockResolvedValueOnce({
        ...pending,
        draft: {
          ...pending.draft,
          version: 3,
          reviewStatus: 'APPROVED',
          publicationStatus: 'PUBLISHED',
        },
      })
    const { wrapper } = await setup(
      ReviewDetailPage,
      '/admin/competition-submissions/111',
      'MODERATOR',
    )
    for (const box of wrapper.findAll('input[type=checkbox]')) await box.setValue(true)
    await click(wrapper, '通过审核并公开')
    expect(wrapper.get('.el-alert--warning').text()).toContain('操作已成功，但最新状态未能读取')
    expect(wrapper.text()).toContain('不要重复提交')
    expect(wrapper.findComponent(ReviewDecisionForm).exists()).toBe(false)
    await click(wrapper, '读取服务器状态')
    expect(wrapper.get('.el-alert--success').text()).toContain('本版本已通过平台审核并公开')
    expect(moderationApi.decide).toHaveBeenCalledTimes(1)
    expect(moderationApi.detail).toHaveBeenCalledTimes(3)
  })

  it('does not apply an old successful refresh or feedback after navigating to another review', async () => {
    const pending = {
      draft: { ...structuredClone(draft), reviewStatus: 'PENDING' },
      assignedToMe: true,
      events: [],
    }
    const oldRefresh = deferred<Awaited<ReturnType<typeof moderationApi.detail>>>()
    vi.mocked(moderationApi.detail)
      .mockResolvedValueOnce(pending)
      .mockReturnValueOnce(oldRefresh.promise)
      .mockResolvedValueOnce({
        ...pending,
        draft: {
          ...pending.draft,
          id: '22',
          revisionId: '222',
          content: { ...pending.draft.content, title: '另一个待审版本' },
        },
      })
    const { wrapper, router } = await setup(
      ReviewDetailPage,
      '/admin/competition-submissions/111',
      'MODERATOR',
    )
    for (const box of wrapper.findAll('input[type=checkbox]')) await box.setValue(true)
    await click(wrapper, '通过审核并公开')
    await router.push('/admin/competition-submissions/222')
    await flushPromises()
    await wrapper.get('#review-reason').setValue('新页面尚未提交的理由')
    oldRefresh.resolve({
      ...pending,
      draft: {
        ...pending.draft,
        version: 3,
        reviewStatus: 'APPROVED',
        publicationStatus: 'PUBLISHED',
      },
    })
    await flushPromises()
    expect(wrapper.text()).toContain('另一个待审版本')
    expect(wrapper.text()).not.toContain('本版本已通过平台审核并公开')
    expect((wrapper.get('#review-reason').element as HTMLTextAreaElement).value).toBe(
      '新页面尚未提交的理由',
    )
  })

  it('does not render unassigned review detail and supports an explicit retry', async () => {
    vi.mocked(moderationApi.detail).mockRejectedValueOnce(
      new ApiError(404, { code: 'NOT_FOUND', message: '未获分配' }),
    )
    const { wrapper } = await setup(
      ReviewDetailPage,
      '/admin/competition-submissions/111',
      'MODERATOR',
    )
    expect(wrapper.text()).toContain('未找到可访问的资料')
    expect(wrapper.text()).not.toContain('测试资格原文')
    await click(wrapper, '重新加载')
    expect(wrapper.text()).toContain('测试资格原文')
  })

  it('displays public source facts as text and distinguishes platform review from official certification', async () => {
    const { wrapper } = await setup(PublicCompetitionDetailPage, '/competitions/11', null)
    expect(wrapper.text()).toContain('平台审核不是官方认证')
    expect(wrapper.text()).toContain('未知')
    expect(wrapper.text()).toContain('https://example.com/test-notice')
    expect(wrapper.find('a[href="https://example.com/test-notice"]').exists()).toBe(false)
    expect(moderationApi.publicDetail).toHaveBeenCalledWith('11')
  })

  it('filters before paging, needs confirmation and keeps the newest incoming item unread', async () => {
    const { wrapper } = await setup(NotificationsPage, '/notifications')
    await click(wrapper, '只看未读')
    expect(moderationApi.notifications).toHaveBeenLastCalledWith(1, true)
    await click(wrapper, '全部标为已读')
    await click(wrapper, '取消')
    expect(moderationApi.markThrough).not.toHaveBeenCalled()
    await click(wrapper, '全部标为已读')
    vi.mocked(moderationApi.markThrough).mockResolvedValueOnce(1)
    vi.mocked(moderationApi.notifications).mockResolvedValueOnce({
      items: [{ ...notification, id: '96', title: '确认时到达的新通知' }],
      page: 1,
      size: 20,
      total: 1,
      unreadCount: 1,
    })
    await click(wrapper, '确认全部已读')
    expect(moderationApi.markThrough).toHaveBeenCalledExactlyOnceWith('91')
    expect(moderationApi.markRead).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('确认时到达的新通知')
    expect(wrapper.text()).toContain('未读1条')
    expect(wrapper.text()).not.toContain('确认全部已读')
  })

  it('drops a pending batch on refresh, filter changes and session transitions', async () => {
    const { wrapper, session } = await setup(NotificationsPage, '/notifications')
    for (const action of ['刷新通知', '只看未读']) {
      await click(wrapper, '全部标为已读')
      await click(wrapper, action)
      expect(wrapper.text()).not.toContain('确认全部已读')
    }
    await click(wrapper, '全部标为已读')
    session.authGeneration++
    await flushPromises()
    expect(wrapper.text()).not.toContain('确认全部已读')
    expect(moderationApi.markThrough).not.toHaveBeenCalled()
    expect(moderationApi.notifications).toHaveBeenLastCalledWith(1, false)
  })

  it('leaves unread items in place on a failed batch, and handles a filtered empty list', async () => {
    const { wrapper } = await setup(NotificationsPage, '/notifications')
    vi.mocked(moderationApi.markThrough).mockRejectedValueOnce(new Error('offline'))
    await click(wrapper, '全部标为已读')
    await click(wrapper, '确认全部已读')
    expect(wrapper.text()).toContain('未读1条')
    vi.mocked(moderationApi.notifications).mockResolvedValueOnce({
      items: [],
      page: 1,
      size: 20,
      total: 0,
      unreadCount: 0,
    })
    await click(wrapper, '只看未读')
    expect(wrapper.text()).toContain('没有未读通知')
    expect(wrapper.text()).not.toContain('全部标为已读')
    await click(wrapper, '查看全部通知')
    expect(wrapper.text()).toContain(notification.title)
  })

  it('marks notifications read through the API and refuses unexpected target routes', async () => {
    vi.mocked(moderationApi.notifications)
      .mockResolvedValueOnce({
        items: [notification, { ...notification, id: '92', targetPath: 'https://example.com' }],
        page: 1,
        size: 20,
        total: 2,
        unreadCount: 2,
      })
      .mockResolvedValueOnce({
        items: [{ ...notification, readAt: '2026-11-05T01:00:00Z' }],
        page: 1,
        size: 20,
        total: 1,
        unreadCount: 0,
      })
    const { wrapper } = await setup(NotificationsPage, '/notifications')
    expect(wrapper.findAll('a').filter((link) => link.text() === '查看相关事项')).toHaveLength(1)
    expect(wrapper.find('a[href="https://example.com"]').exists()).toBe(false)
    await click(wrapper, '标为已读')
    expect(moderationApi.markRead).toHaveBeenCalledWith('91')
    expect(wrapper.text()).toContain('未读0条')
  })

  it.each([
    '/account/teams/11/received-reviews/21/appeal/decision',
    '/account/teams/11/reviews/21/appeal-decision',
  ])('renders the exact appeal link %s without automatically marking it read', async (path) => {
    vi.mocked(moderationApi.notifications).mockResolvedValue({
      items: [{ ...notification, kind: 'REVIEW_APPEAL_DECIDED', targetPath: path }],
      page: 1,
      size: 20,
      total: 1,
      unreadCount: 1,
    })
    const { wrapper } = await setup(NotificationsPage, '/notifications')
    // 提醒设置由消息模块导航统一提供，通知标题不再重复放置入口。
    expect(wrapper.find('.page-title-row a[href="/account/reminders"]').exists()).toBe(false)
    expect(wrapper.findAll('.notification-actions a').map((a) => a.attributes('href'))).toEqual([
      path,
    ])
    expect(wrapper.text()).toContain('未读1条')
    expect(moderationApi.markRead).not.toHaveBeenCalled()
  })

  it('discards delayed private notifications after the same account reauthenticates', async () => {
    const old = deferred<Awaited<ReturnType<typeof moderationApi.notifications>>>()
    vi.mocked(moderationApi.notifications)
      .mockReturnValueOnce(old.promise)
      .mockResolvedValueOnce({
        items: [{ ...notification, title: '重新登录后的通知' }],
        page: 1,
        size: 20,
        total: 1,
        unreadCount: 1,
      })
    const { wrapper, session } = await setup(NotificationsPage, '/notifications')
    session.authGeneration++
    await flushPromises()
    old.resolve({
      items: [{ ...notification, title: '旧身份迟到的通知' }],
      page: 1,
      size: 20,
      total: 1,
      unreadCount: 1,
    })
    await flushPromises()
    expect(wrapper.text()).toContain('重新登录后的通知')
    expect(wrapper.text()).not.toContain('旧身份迟到的通知')
  })

  it.each([
    ['COMPETITION_ARCHIVED', '赛事已归档'],
    ['COMPETITION_SUSPENDED', '赛事信息正在复核'],
  ])(
    'shows a fixed public summary for %s without rendering server private text',
    async (code, title) => {
      vi.mocked(moderationApi.publicDetail).mockRejectedValue(
        new ApiError(404, { code, message: 'PRIVATE-EVIDENCE' }),
      )
      const { wrapper } = await setup(PublicCompetitionDetailPage, '/competitions/11', null)
      expect(wrapper.text()).toContain(title)
      expect(wrapper.text()).not.toContain('PRIVATE-EVIDENCE')
      expect(wrapper.find('.official-links').exists()).toBe(false)
      expect(wrapper.text()).not.toContain('测试草稿')
    },
  )
  it('keeps unknown and never-public objects generic', async () => {
    vi.mocked(moderationApi.publicDetail).mockRejectedValue(
      new ApiError(404, { code: 'NOT_FOUND', message: '未找到该对象' }),
    )
    const { wrapper } = await setup(PublicCompetitionDetailPage, '/competitions/11', null)
    expect(wrapper.text()).toContain('未找到可访问的资料')
    expect(wrapper.text()).not.toContain('赛事已归档')
  })
  it('clears the summary after a retry succeeds', async () => {
    const original = await moderationApi.publicDetail('11')
    vi.mocked(moderationApi.publicDetail)
      .mockRejectedValueOnce(new ApiError(404, { code: 'COMPETITION_ARCHIVED', message: '已归档' }))
      .mockResolvedValueOnce(original)
    const { wrapper } = await setup(PublicCompetitionDetailPage, '/competitions/11', null)
    await click(wrapper, '重新查看')
    expect(wrapper.text()).toContain('测试草稿')
    expect(wrapper.text()).not.toContain('赛事已归档')
  })
  it('discards a late summary from a different route', async () => {
    let reject!: (reason: unknown) => void
    const original = await moderationApi.publicDetail('12')
    vi.mocked(moderationApi.publicDetail)
      .mockReturnValueOnce(
        new Promise((_, fail) => {
          reject = fail
        }),
      )
      .mockResolvedValueOnce(original)
    const { wrapper, router } = await setup(PublicCompetitionDetailPage, '/competitions/11', null)
    await router.push('/competitions/12')
    await flushPromises()
    reject(new ApiError(404, { code: 'COMPETITION_ARCHIVED', message: '旧对象归档' }))
    await flushPromises()
    expect(wrapper.text()).toContain('测试草稿')
    expect(wrapper.text()).not.toContain('赛事已归档')
  })
  it('never lets an older same-page refresh overwrite the newest read', async () => {
    const old = deferred<string>()
    const read = vi.fn().mockReturnValueOnce(old.promise).mockResolvedValueOnce('新结果')
    const Harness = defineComponent({
      setup() {
        return usePageRead(read)
      },
      template: '<div>{{data}}<button @click="reload">刷新</button></div>',
    })
    const { wrapper } = await setup(Harness, '/', null)
    await click(wrapper, '刷新')
    expect(wrapper.text()).toContain('新结果')
    old.resolve('旧结果')
    await flushPromises()
    expect(wrapper.text()).toContain('新结果')
    expect(wrapper.text()).not.toContain('旧结果')
  })
})
