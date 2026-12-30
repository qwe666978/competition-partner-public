import { http } from '../../../api/http'
export interface PublicationItem {
  id: string
  title: string
  publicationStatus: string
  publicationVersion: number
}
export interface PublicationPage {
  items: PublicationItem[]
  page: number
  size: number
  total: number
}
export interface PublicationDetail extends PublicationItem {
  currentRevisionId: string
  contentVersion: number
  events: {
    action: string
    fromStatus: string
    toStatus: string
    version: number
    reason: string
    createdAt: string
  }[]
}
export interface PublicationAction {
  expectedPublicationVersion: number
  expectedRevisionId: string
  expectedContentVersion: number
  reason: string
}
export interface PublicationHistoryPage {
  items: PublicationDetail['events']
  page: number
  size: number
  total: number
}
export type PublicationReceipt = Pick<
  PublicationItem,
  'id' | 'publicationVersion' | 'publicationStatus'
>
const path = '/admin/competition-publication'
export const publicationApi = {
  async ownerHistory(id: string, page: number): Promise<PublicationHistoryPage> {
    return (
      await http.get<{ data: PublicationHistoryPage }>(
        `/me/competition-drafts/${encodeURIComponent(id)}/publication-history`,
        { params: { page, size: 20 } },
      )
    ).data.data
  },
  async list(page: number): Promise<PublicationPage> {
    return (await http.get<{ data: PublicationPage }>(path, { params: { page, size: 20 } })).data
      .data
  },
  async detail(id: string): Promise<PublicationDetail> {
    return (await http.get<{ data: PublicationDetail }>(`${path}/${encodeURIComponent(id)}`)).data
      .data
  },
  async change(
    id: string,
    action: 'archive' | 'release',
    body: PublicationAction,
    key: string,
  ): Promise<PublicationReceipt> {
    return (
      await http.post<{ data: PublicationReceipt }>(
        `${path}/${encodeURIComponent(id)}/${action}`,
        body,
        { headers: { 'Idempotency-Key': key } },
      )
    ).data.data
  },
}
