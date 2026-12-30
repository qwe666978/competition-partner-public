import { http } from '../../../api/http'
import type { ArchiveAppealItem } from './appealApi'
export interface AppealReviewItem {
  id: string
  scopeId: string
  archiveVersion: number
  createdAt: string
  archiveCurrent: boolean
}
export interface AppealReviewPage {
  items: AppealReviewItem[]
  page: number
  size: number
  total: number
}
export interface AppealReviewDetail {
  appeal: ArchiveAppealItem
  scopeId: string
  archiveReason: string
  publicationStatus: string
  publicationVersion: number
  archiveCurrent: boolean
}
export interface AppealDecision {
  expectedArchiveVersion: number
  expectedPublicationVersion: number
  decision: string
  reason: string
}
const path = '/admin/archive-appeals'
export const appealReviewApi = {
  async queue(page: number): Promise<AppealReviewPage> {
    return (await http.get<{ data: AppealReviewPage }>(path, { params: { page, size: 20 } })).data
      .data
  },
  async detail(id: string): Promise<AppealReviewDetail> {
    return (await http.get<{ data: AppealReviewDetail }>(`${path}/${encodeURIComponent(id)}`)).data
      .data
  },
  async decide(
    id: string,
    body: AppealDecision,
    key: string,
  ): Promise<{ id: string; state: string; publicationStatus: string; publicationVersion: number }> {
    return (
      await http.post(`${path}/${encodeURIComponent(id)}/decision`, body, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
  },
}
