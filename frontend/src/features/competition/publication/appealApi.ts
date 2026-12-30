import { http } from '../../../api/http'
export interface ArchiveAppealItem {
  id: string
  archiveVersion: number
  reason: string
  state: string
  createdAt: string
  decisionReason: string | null
  decidedAt: string | null
}
export interface ArchiveAppealPage {
  items: ArchiveAppealItem[]
  page: number
  size: number
  total: number
  publicationStatus: string
  publicationVersion: number
  canSubmit: boolean
}
export interface ArchiveAppealRequest {
  archiveVersion: number
  reason: string
}
const path = (id: string) => `/me/competition-drafts/${encodeURIComponent(id)}/archive-appeals`
export const appealApi = {
  async list(id: string, page: number): Promise<ArchiveAppealPage> {
    return (await http.get<{ data: ArchiveAppealPage }>(path(id), { params: { page, size: 20 } }))
      .data.data
  },
  async submit(
    id: string,
    body: ArchiveAppealRequest,
    key: string,
  ): Promise<{ id: string; archiveVersion: number; state: string }> {
    return (await http.post(path(id), body, { headers: { 'Idempotency-Key': key } })).data.data
  },
}
