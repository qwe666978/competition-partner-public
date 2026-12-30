import { http } from '../../../api/http'
import type {
  ActionResult,
  Page,
  ReviewItem,
  ReviewDetail,
  ReviewChecks,
  PublicItem,
  PublicCompetition,
  NotificationPage,
} from './types'

const encoded = encodeURIComponent
export const moderationApi = {
  async ownerAction(
    id: string,
    action: 'submit' | 'withdraw' | 'revisions',
    expectedVersion: number,
    key: string,
  ): Promise<ActionResult> {
    return (
      await http.post<{ data: ActionResult }>(
        `/me/competition-drafts/${encoded(id)}/${action}`,
        { expectedVersion },
        { headers: { 'Idempotency-Key': key } },
      )
    ).data.data
  },
  async queue(page = 1): Promise<Page<ReviewItem>> {
    return (
      await http.get<{ data: Page<ReviewItem> }>('/admin/competition-submissions', {
        params: { page, size: 20 },
      })
    ).data.data
  },
  async claim(id: string, expectedVersion: number, key: string): Promise<ActionResult> {
    return (
      await http.post<{ data: ActionResult }>(
        `/admin/competition-submissions/${encoded(id)}/claim`,
        { expectedVersion },
        { headers: { 'Idempotency-Key': key } },
      )
    ).data.data
  },
  async detail(id: string): Promise<ReviewDetail> {
    return (await http.get<{ data: ReviewDetail }>(`/admin/competition-submissions/${encoded(id)}`))
      .data.data
  },
  async decide(
    id: string,
    action: 'approve' | 'reject',
    body: { expectedVersion: number; checks?: ReviewChecks; reason?: string },
    key: string,
  ): Promise<ActionResult> {
    return (
      await http.post<{ data: ActionResult }>(
        `/admin/competition-submissions/${encoded(id)}/${action}`,
        body,
        { headers: { 'Idempotency-Key': key } },
      )
    ).data.data
  },
  async publicList(page = 1): Promise<Page<PublicItem>> {
    return (
      await http.get<{ data: Page<PublicItem> }>('/competitions', { params: { page, size: 20 } })
    ).data.data
  },
  async publicDetail(id: string): Promise<PublicCompetition> {
    return (await http.get<{ data: PublicCompetition }>(`/competitions/${encoded(id)}`)).data.data
  },
  async notifications(page = 1, unreadOnly = false): Promise<NotificationPage> {
    return (
      await http.get<{ data: NotificationPage }>('/notifications', {
        params: { page, size: 20, ...(unreadOnly ? { unreadOnly: true } : {}) },
      })
    ).data.data
  },
  async markThrough(id: string): Promise<number> {
    return (await http.put<{ data: number }>(`/notifications/${encoded(id)}/read-through`)).data
      .data
  },
  async markRead(id: string): Promise<{ id: string; readAt: string }> {
    return (
      await http.put<{ data: { id: string; readAt: string } }>(`/notifications/${encoded(id)}/read`)
    ).data.data
  },
}
