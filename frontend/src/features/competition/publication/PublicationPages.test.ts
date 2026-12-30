import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { flushPromises, mount } from '@vue/test-utils'
import type { Component } from 'vue'
import type { UserProfile } from '../../auth/types'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { publicationApi, type PublicationDetail } from './api'
import PublicationListPage from './PublicationListPage.vue'
import PublicationDetailPage from './PublicationDetailPage.vue'
import OwnerPublicationHistory from './OwnerPublicationHistory.vue'
import OwnerArchiveAppeals from './OwnerArchiveAppeals.vue'
import AppealReviewDetailPage from './AppealReviewDetailPage.vue'
import AppealReviewQueuePage from './AppealReviewQueuePage.vue'
import { appealReviewApi, type AppealReviewDetail } from './appealReviewApi'
vi.mock('./appealReviewApi', () => ({
  appealReviewApi: { queue: vi.fn(), detail: vi.fn(), decide: vi.fn() },
}))
import { appealApi, type ArchiveAppealPage } from './appealApi'
vi.mock('./appealApi', () => ({ appealApi: { list: vi.fn(), submit: vi.fn() } }))
vi.mock('./api', () => ({
  publicationApi: { list: vi.fn(), detail: vi.fn(), change: vi.fn(), ownerHistory: vi.fn() },
}))
const user: UserProfile = {
  id: '1',
  email: 'publication-ui@example.test',
  nickname: '公开管理测试',
  school: null,
  major: null,
  cityCode: null,
  bio: null,
  background: null,
  visibility: 'PRIVATE',
  discoverable: false,
  version: 0,
  emailVerified: false,
  roles: ['MODERATOR'],
}
const detail: PublicationDetail = {
  id: '11',
  title: '非真实赛事',
  publicationStatus: 'PUBLISHED',
  publicationVersion: 0,
  currentRevisionId: '111',
  contentVersion: 2,
  events: [],
}
const reviewDetail: AppealReviewDetail = {
  appeal: {
    id: '11',
    archiveVersion: 1,
    reason: '投稿人事实说明',
    state: 'PENDING',
    createdAt: '2026-11-11T00:00:00Z',
    decisionReason: null,
    decidedAt: null,
  },
  scopeId: '21',
  archiveReason: '原归档说明',
  publicationStatus: 'ARCHIVED',
  publicationVersion: 1,
  archiveCurrent: true,
}
const receipt = {
  id: '11',
  title: '非真实赛事',
  publicationStatus: 'ARCHIVED',
  publicationVersion: 1,
}
function deferred<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((done) => {
    resolve = done
  })
  return { promise, resolve }
}
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(appealReviewApi.queue).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  vi.mocked(appealReviewApi.detail).mockResolvedValue(structuredClone(reviewDetail))
  vi.mocked(appealReviewApi.decide).mockResolvedValue({
    id: '11',
    state: 'SUPPORTED',
    publicationStatus: 'SUSPENDED',
    publicationVersion: 2,
  })
  vi.mocked(appealApi.list).mockResolvedValue({
    items: [],
    page: 1,
    size: 20,
    total: 0,
    publicationStatus: 'ARCHIVED',
    publicationVersion: 1,
    canSubmit: true,
  })
  vi.mocked(appealApi.submit).mockResolvedValue({ id: '91', archiveVersion: 1, state: 'PENDING' })
  vi.mocked(publicationApi.list).mockResolvedValue({ items: [], page: 1, size: 20, total: 0 })
  vi.mocked(publicationApi.detail).mockResolvedValue(structuredClone(detail))
  vi.mocked(publicationApi.change).mockResolvedValue(receipt)
  vi.mocked(publicationApi.ownerHistory).mockResolvedValue({
    items: [],
    page: 1,
    size: 20,
    total: 0,
  })
})
async function setup(
  component: Component,
  role: string | null = 'MODERATOR',
  props: Record<string, unknown> = {},
) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (role) session.user = { ...user, roles: [role] }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/admin/competition-publication', component },
      { path: '/admin/competition-publication/:id', component },
      { path: '/admin/competition-submissions', component },
      { path: '/login', component },
    ],
  })
  await router.push('/admin/competition-publication/11')
  await router.isReady()
  const wrapper = mount(component, { props, global: { plugins: [pinia, router] } })
  await flushPromises()
  return { wrapper, session, router }
}
describe('publication controls', () => {
  async function confirmDecision(wrapper: ReturnType<typeof mount>) {
    await wrapper.get('#appeal-decision').setValue('SUPPORTED')
    await wrapper.get('textarea').setValue('独立复核说明')
    await wrapper.get('input[type=checkbox]').setValue(true)
  }
  it('blocks guest and ordinary-user reads of appeal review pages', async () => {
    const guest = await setup(AppealReviewDetailPage, null)
    expect(guest.wrapper.text()).toContain('登录后继续')
    expect(appealReviewApi.detail).not.toHaveBeenCalled()
    const userPage = await setup(AppealReviewQueuePage, 'USER')
    expect(userPage.wrapper.text()).toContain('没有此页面的操作权限')
    expect(appealReviewApi.queue).not.toHaveBeenCalled()
  })
  it('shows an empty independent-review queue clearly', async () => {
    const { wrapper } = await setup(AppealReviewQueuePage)
    expect(wrapper.text()).toContain('暂无可独立复核')
  })
  it('requires a confirmed decision and sends both bound versions', async () => {
    const { wrapper } = await setup(AppealReviewDetailPage)
    await wrapper.get('form').trigger('submit')
    expect(appealReviewApi.decide).not.toHaveBeenCalled()
    await confirmDecision(wrapper)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(appealReviewApi.decide).toHaveBeenCalledWith(
      '11',
      {
        expectedArchiveVersion: 1,
        expectedPublicationVersion: 1,
        decision: 'SUPPORTED',
        reason: '独立复核说明',
      },
      expect.any(String),
    )
  })
  it('offers only non-merits closure when archive changed and escapes private text', async () => {
    vi.mocked(appealReviewApi.detail).mockResolvedValue({
      ...reviewDetail,
      archiveCurrent: false,
      publicationStatus: 'SUSPENDED',
      publicationVersion: 2,
      archiveReason: '<img src=x onerror=alert(1)>',
    })
    const { wrapper } = await setup(AppealReviewDetailPage)
    expect(wrapper.get('#appeal-decision').find('option[value="SUPPORTED"]').exists()).toBe(false)
    expect(wrapper.get('#appeal-decision').find('option[value="CLOSED_CHANGED"]').exists()).toBe(
      true,
    )
    expect(wrapper.text()).toContain('<img src=x onerror=alert(1)>')
    expect(wrapper.find('img').exists()).toBe(false)
  })
  it('preserves uncertain decision input and idempotency keys', async () => {
    vi.mocked(appealReviewApi.decide).mockRejectedValueOnce(
      new ApiError(0, { code: 'NETWORK', message: '网络中断' }),
    )
    const { wrapper } = await setup(AppealReviewDetailPage)
    await confirmDecision(wrapper)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect((wrapper.get('textarea').element as HTMLTextAreaElement).value).toBe('独立复核说明')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(vi.mocked(appealReviewApi.decide).mock.calls[0]![2]).toBe(
      vi.mocked(appealReviewApi.decide).mock.calls[1]![2],
    )
  })
  it('blocks stale decisions until an explicit refresh', async () => {
    vi.mocked(appealReviewApi.decide).mockRejectedValueOnce(
      new ApiError(409, { code: 'APPEAL_REVIEW_CONFLICT', message: '状态变化' }),
    )
    const { wrapper } = await setup(AppealReviewDetailPage)
    await confirmDecision(wrapper)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    await wrapper.get('form').trigger('submit')
    expect(appealReviewApi.decide).toHaveBeenCalledTimes(1)
    await wrapper
      .findAll('button')
      .find((b) => b.text() === '读取最新申诉')!
      .trigger('click')
    await flushPromises()
    expect((wrapper.get('input[type=checkbox]').element as HTMLInputElement).checked).toBe(false)
  })
  it('does not repeat a saved decision when followup read fails', async () => {
    const { wrapper } = await setup(AppealReviewDetailPage)
    vi.mocked(appealReviewApi.detail).mockRejectedValueOnce(
      new ApiError(503, { code: 'UNAVAILABLE', message: '读取失败' }),
    )
    await confirmDecision(wrapper)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('结果已保存，但最新记录未能读取')
    expect(appealReviewApi.decide).toHaveBeenCalledTimes(1)
  })
  it('discards a late review result after identity changes', async () => {
    const pending = deferred<Awaited<ReturnType<typeof appealReviewApi.decide>>>()
    vi.mocked(appealReviewApi.decide).mockReturnValueOnce(pending.promise)
    const { wrapper, session } = await setup(AppealReviewDetailPage)
    await confirmDecision(wrapper)
    await wrapper.get('form').trigger('submit')
    session.authGeneration++
    await flushPromises()
    pending.resolve({
      id: '11',
      state: 'SUPPORTED',
      publicationStatus: 'SUSPENDED',
      publicationVersion: 2,
    })
    await flushPromises()
    expect(wrapper.text()).not.toContain('处理结果已保存并通知投稿人')
  })
  const appealProps = { id: '11', refreshKey: 1 }
  it('requires new confirmation when a refresh changes the archive record', async () => {
    const { wrapper } = await setup(OwnerArchiveAppeals, 'USER', appealProps)
    await confirmAppeal(wrapper)
    vi.mocked(appealApi.list).mockResolvedValueOnce({
      items: [],
      page: 1,
      size: 20,
      total: 0,
      publicationStatus: 'ARCHIVED',
      publicationVersion: 3,
      canSubmit: true,
    })
    await wrapper.setProps({ refreshKey: 2 })
    await flushPromises()
    expect((wrapper.get('input[type=checkbox]').element as HTMLInputElement).checked).toBe(false)
    await wrapper.get('form').trigger('submit')
    expect(appealApi.submit).not.toHaveBeenCalled()
    await wrapper.get('input[type=checkbox]').setValue(true)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(appealApi.submit).toHaveBeenCalledWith(
      '11',
      { archiveVersion: 3, reason: '事实补充说明' },
      expect.any(String),
    )
  })
  async function confirmAppeal(wrapper: ReturnType<typeof mount>) {
    await wrapper.get('textarea').setValue('事实补充说明')
    await wrapper.get('input[type=checkbox]').setValue(true)
  }
  it('never reads appeals for a guest', async () => {
    const { wrapper } = await setup(OwnerArchiveAppeals, null, appealProps)
    expect(wrapper.text()).toContain('登录后继续')
    expect(appealApi.list).not.toHaveBeenCalled()
  })
  it('requires explicit text and confirmation and sends the bound archive version', async () => {
    const { wrapper } = await setup(OwnerArchiveAppeals, 'USER', appealProps)
    await wrapper.get('form').trigger('submit')
    expect(appealApi.submit).not.toHaveBeenCalled()
    await confirmAppeal(wrapper)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(appealApi.submit).toHaveBeenCalledWith(
      '11',
      { archiveVersion: 1, reason: '事实补充说明' },
      expect.any(String),
    )
    expect(wrapper.text()).toContain('申诉已记录，提交不会恢复公开')
  })
  it('keeps uncertain submission input and reuses the same idempotency key', async () => {
    vi.mocked(appealApi.submit).mockRejectedValueOnce(
      new ApiError(0, { code: 'NETWORK', message: '网络中断' }),
    )
    const { wrapper } = await setup(OwnerArchiveAppeals, 'USER', appealProps)
    await confirmAppeal(wrapper)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect((wrapper.get('textarea').element as HTMLTextAreaElement).value).toBe('事实补充说明')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(vi.mocked(appealApi.submit).mock.calls[0]![2]).toBe(
      vi.mocked(appealApi.submit).mock.calls[1]![2],
    )
  })
  it('blocks a conflict until explicit re-read', async () => {
    vi.mocked(appealApi.submit).mockRejectedValueOnce(
      new ApiError(409, { code: 'ARCHIVE_APPEAL_CONFLICT', message: '记录已变化' }),
    )
    const { wrapper } = await setup(OwnerArchiveAppeals, 'USER', appealProps)
    await confirmAppeal(wrapper)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    await wrapper.get('form').trigger('submit')
    expect(appealApi.submit).toHaveBeenCalledTimes(1)
    await wrapper
      .findAll('button')
      .find((b) => b.text() === '读取申诉记录')!
      .trigger('click')
    await flushPromises()
    expect((wrapper.get('input[type=checkbox]').element as HTMLInputElement).checked).toBe(false)
  })
  it('does not resubmit after a saved action whose followup read fails', async () => {
    const { wrapper } = await setup(OwnerArchiveAppeals, 'USER', appealProps)
    vi.mocked(appealApi.list).mockRejectedValueOnce(
      new ApiError(503, { code: 'UNAVAILABLE', message: '读取失败' }),
    )
    await confirmAppeal(wrapper)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('申诉已提交，但记录未能刷新')
    expect(appealApi.submit).toHaveBeenCalledTimes(1)
  })
  it('discards a late appeal write after identity changes', async () => {
    const pending = deferred<{ id: string; archiveVersion: number; state: string }>()
    vi.mocked(appealApi.submit).mockReturnValueOnce(pending.promise)
    const { wrapper, session } = await setup(OwnerArchiveAppeals, 'USER', appealProps)
    await confirmAppeal(wrapper)
    await wrapper.get('form').trigger('submit')
    session.authGeneration++
    await flushPromises()
    pending.resolve({ id: '91', archiveVersion: 1, state: 'PENDING' })
    await flushPromises()
    expect(wrapper.text()).not.toContain('申诉已记录，提交不会恢复公开')
  })
  it('escapes private appeal text and paginates records without offering a duplicate pending submission', async () => {
    const page: ArchiveAppealPage = {
      items: [
        {
          id: '91',
          archiveVersion: 1,
          reason: '<img src=x onerror=alert(1)>',
          state: 'PENDING',
          createdAt: '2026-11-11T00:00:00Z',
          decisionReason: null,
          decidedAt: null,
        },
      ],
      page: 1,
      size: 20,
      total: 21,
      publicationStatus: 'ARCHIVED',
      publicationVersion: 1,
      canSubmit: false,
    }
    vi.mocked(appealApi.list).mockResolvedValue(page)
    const { wrapper } = await setup(OwnerArchiveAppeals, 'USER', appealProps)
    expect(wrapper.text()).toContain('<img src=x onerror=alert(1)>')
    expect(wrapper.find('img').exists()).toBe(false)
    expect(wrapper.find('form').exists()).toBe(false)
    await wrapper
      .findAll('button')
      .find((b) => b.text() === '下一页申诉')!
      .trigger('click')
    await flushPromises()
    expect(appealApi.list).toHaveBeenLastCalledWith('11', 2)
  })
  const historyProps = { id: '11', refreshKey: 1 }
  it('does not request owner history for a guest', async () => {
    const { wrapper } = await setup(OwnerPublicationHistory, null, historyProps)
    expect(wrapper.text()).toContain('登录后继续')
    expect(publicationApi.ownerHistory).not.toHaveBeenCalled()
  })
  it('lets an ordinary owner view an empty history', async () => {
    const { wrapper } = await setup(OwnerPublicationHistory, 'USER', historyProps)
    expect(publicationApi.ownerHistory).toHaveBeenCalledWith('11', 1)
    expect(wrapper.text()).toContain('暂无公开处理记录')
  })
  it('escapes reasons and paginates private history', async () => {
    vi.mocked(publicationApi.ownerHistory)
      .mockResolvedValueOnce({
        items: [
          {
            action: 'ARCHIVED',
            fromStatus: 'PUBLISHED',
            toStatus: 'ARCHIVED',
            version: 1,
            reason: '<img src=x onerror=alert(1)>',
            createdAt: '2026-11-11T00:00:00Z',
          },
        ],
        page: 1,
        size: 20,
        total: 21,
      })
      .mockResolvedValueOnce({ items: [], page: 2, size: 20, total: 21 })
    const { wrapper } = await setup(OwnerPublicationHistory, 'USER', historyProps)
    expect(wrapper.text()).toContain('<img src=x onerror=alert(1)>')
    expect(wrapper.find('img').exists()).toBe(false)
    await wrapper
      .findAll('button')
      .find((b) => b.text() === '下一页记录')!
      .trigger('click')
    await flushPromises()
    expect(publicationApi.ownerHistory).toHaveBeenLastCalledWith('11', 2)
  })
  it('distinguishes a failed history read from an empty history and retries', async () => {
    vi.mocked(publicationApi.ownerHistory).mockRejectedValueOnce(
      new ApiError(503, { code: 'UNAVAILABLE', message: '记录暂不可读' }),
    )
    const { wrapper } = await setup(OwnerPublicationHistory, 'USER', historyProps)
    expect(wrapper.text()).toContain('记录暂不可读')
    expect(wrapper.text()).not.toContain('暂无公开处理记录')
    await wrapper
      .findAll('button')
      .find((b) => b.text() === '重新加载')!
      .trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('暂无公开处理记录')
  })
  it('drops old history after identity changes', async () => {
    const pending = deferred<Awaited<ReturnType<typeof publicationApi.ownerHistory>>>()
    vi.mocked(publicationApi.ownerHistory).mockReturnValueOnce(pending.promise)
    const { wrapper, session } = await setup(OwnerPublicationHistory, 'USER', historyProps)
    session.authGeneration++
    await flushPromises()
    pending.resolve({
      items: [
        {
          action: 'ARCHIVED',
          fromStatus: 'PUBLISHED',
          toStatus: 'ARCHIVED',
          version: 1,
          reason: '旧身份私有说明',
          createdAt: '2026-11-11T00:00:00Z',
        },
      ],
      page: 1,
      size: 20,
      total: 1,
    })
    await flushPromises()
    expect(wrapper.text()).not.toContain('旧身份私有说明')
  })
  it('requires login without reading private control data', async () => {
    const { wrapper } = await setup(PublicationListPage, null)
    expect(wrapper.text()).toContain('登录后继续')
    expect(publicationApi.list).not.toHaveBeenCalled()
  })
  it('blocks ordinary user reads', async () => {
    const { wrapper } = await setup(PublicationDetailPage, 'USER')
    expect(wrapper.text()).toContain('没有此页面的操作权限')
    expect(publicationApi.detail).not.toHaveBeenCalled()
  })
  it('shows an empty reviewer queue', async () => {
    const { wrapper } = await setup(PublicationListPage)
    expect(wrapper.text()).toContain('暂无可管理赛事')
  })
  it('requires explicit confirmation and sends both content and control versions', async () => {
    const { wrapper } = await setup(PublicationDetailPage)
    await wrapper.get('#publication-reason').setValue('测试归档原因')
    await wrapper.get('form').trigger('submit')
    expect(publicationApi.change).not.toHaveBeenCalled()
    await wrapper.get('input[type=checkbox]').setValue(true)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(publicationApi.change).toHaveBeenCalledWith(
      '11',
      'archive',
      {
        expectedPublicationVersion: 0,
        expectedRevisionId: '111',
        expectedContentVersion: 2,
        reason: '测试归档原因',
      },
      expect.any(String),
    )
  })
  it('preserves uncertain input and request key for the same retry', async () => {
    vi.mocked(publicationApi.change).mockRejectedValue(
      new ApiError(500, { code: 'INTERNAL_ERROR', message: '暂不可用' }),
    )
    const { wrapper } = await setup(PublicationDetailPage)
    await wrapper.get('#publication-reason').setValue('保留原因')
    await wrapper.get('input[type=checkbox]').setValue(true)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect((wrapper.get('#publication-reason').element as HTMLTextAreaElement).value).toBe(
      '保留原因',
    )
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(vi.mocked(publicationApi.change).mock.calls[0]![3]).toBe(
      vi.mocked(publicationApi.change).mock.calls[1]![3],
    )
  })
  it('blocks writes after conflict until explicit refresh', async () => {
    vi.mocked(publicationApi.change).mockRejectedValue(
      new ApiError(409, { code: 'PUBLICATION_CONFLICT', message: '版本变化' }),
    )
    const { wrapper } = await setup(PublicationDetailPage)
    await wrapper.get('#publication-reason').setValue('测试')
    await wrapper.get('input[type=checkbox]').setValue(true)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    await wrapper.get('form').trigger('submit')
    expect(publicationApi.change).toHaveBeenCalledTimes(1)
    await wrapper.get('.page-title-row button').trigger('click')
    await flushPromises()
    expect(wrapper.get('#publication-reason').attributes('disabled')).toBeUndefined()
    expect((wrapper.get('input[type=checkbox]').element as HTMLInputElement).checked).toBe(false)
  })
  it('ignores a late write result after identity changes', async () => {
    const pending = deferred<typeof receipt>()
    vi.mocked(publicationApi.change).mockReturnValue(pending.promise)
    const { wrapper, session } = await setup(PublicationDetailPage)
    await wrapper.get('#publication-reason').setValue('旧账号原因')
    await wrapper.get('input[type=checkbox]').setValue(true)
    await wrapper.get('form').trigger('submit')
    session.user = { ...user, id: '2' }
    session.authGeneration++
    await flushPromises()
    pending.resolve(receipt)
    await flushPromises()
    expect(wrapper.text()).not.toContain('已归档，公开入口停止展示')
    expect((wrapper.get('#publication-reason').element as HTMLTextAreaElement).value).toBe('')
  })
  it('reports a saved action with failed follow-up read without resubmitting', async () => {
    const { wrapper } = await setup(PublicationDetailPage)
    vi.mocked(publicationApi.detail).mockRejectedValue(
      new ApiError(503, { code: 'UNAVAILABLE', message: '读取失败' }),
    )
    await wrapper.get('#publication-reason').setValue('测试')
    await wrapper.get('input[type=checkbox]').setValue(true)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('处理已保存，但最新状态未能读取')
    expect(wrapper.find('form').exists()).toBe(false)
    expect(publicationApi.change).toHaveBeenCalledTimes(1)
  })
  it('makes clear that release does not restore publication and renders history as text', async () => {
    vi.mocked(publicationApi.detail).mockResolvedValue({
      ...detail,
      publicationStatus: 'ARCHIVED',
      events: [
        {
          action: 'ARCHIVED',
          fromStatus: 'PUBLISHED',
          toStatus: 'ARCHIVED',
          version: 1,
          reason: '<img src=x>测试记录',
          createdAt: '2026-11-11T07:00:00Z',
        },
      ],
    })
    const { wrapper } = await setup(PublicationDetailPage)
    expect(wrapper.text()).toContain('解除归档后仍需重新审核')
    expect(wrapper.text()).toContain('<img src=x>测试记录')
    expect(wrapper.find('img').exists()).toBe(false)
    expect(wrapper.get('form button').text()).toBe('解除归档并等待复审')
  })
})
