import { http } from '../../../api/http'
import type { LeadDecision, LeadDetail, LeadPage, LeadReceipt } from './types'
const base = (review: boolean) => (review ? '/admin/competition-leads' : '/me/competition-leads')
const headers = (key: string) => ({ headers: { 'Idempotency-Key': key } })
export const leadApi = {
  async create(body: { sourceUrl: string; note: string }, key: string): Promise<LeadReceipt> {
    return (await http.post<{ data: LeadReceipt }>('/competition-leads', body, headers(key))).data
      .data
  },
  async list(review: boolean, page: number): Promise<LeadPage> {
    return (await http.get<{ data: LeadPage }>(base(review), { params: { page, size: 20 } })).data
      .data
  },
  async detail(review: boolean, id: string): Promise<LeadDetail> {
    return (await http.get<{ data: LeadDetail }>(`${base(review)}/${encodeURIComponent(id)}`)).data
      .data
  },
  async claim(id: string, expectedVersion: number, key: string): Promise<LeadReceipt> {
    return (
      await http.post<{ data: LeadReceipt }>(
        `${base(true)}/${encodeURIComponent(id)}/claim`,
        { expectedVersion },
        headers(key),
      )
    ).data.data
  },
  async decide(id: string, body: LeadDecision, key: string): Promise<LeadReceipt> {
    return (
      await http.post<{ data: LeadReceipt }>(
        `${base(true)}/${encodeURIComponent(id)}/decide`,
        body,
        headers(key),
      )
    ).data.data
  },
}
