import { http } from '../../../api/http'
import type { RequestStatus } from '../requestFilters'
import type { Receipt } from './api'
export interface CaptainApplication {
  id: string
  teamId: string
  recruitmentVersion: number
  positionCode: string
  positionTitle: string
  state: string
  version: number
  createdAt: string
  expiresAt: string
  deadlinePassed: boolean
  closedAt: string | null
}
export interface CaptainApplicationDetail {
  recruitmentCurrent: boolean
  application: CaptainApplication
  message: string
  closeReason: string | null
}
export const captainApplicationApi = {
  async approve(
    team: string,
    id: string,
    body: { expectedVersion: number; reason: string; eligibilityAcknowledged: boolean },
    key: string,
  ): Promise<Receipt> {
    return (
      await http.post(
        `/me/teams/${encodeURIComponent(team)}/applications/${encodeURIComponent(id)}/approve`,
        body,
        { headers: { 'Idempotency-Key': key } },
      )
    ).data.data
  },
  async reject(
    team: string,
    id: string,
    body: { expectedVersion: number; reason: string },
    key: string,
  ): Promise<Receipt> {
    return (
      await http.post(
        `/me/teams/${encodeURIComponent(team)}/applications/${encodeURIComponent(id)}/reject`,
        body,
        { headers: { 'Idempotency-Key': key } },
      )
    ).data.data
  },
  async list(
    team: string,
    page: number,
    status: RequestStatus = 'ALL',
  ): Promise<{ items: CaptainApplication[]; page: number; size: number; total: number }> {
    return (
      await http.get(`/me/teams/${encodeURIComponent(team)}/applications`, {
        params: { page, size: 20, ...(status === 'ALL' ? {} : { status }) },
      })
    ).data.data
  },
  async detail(team: string, id: string): Promise<CaptainApplicationDetail> {
    return (
      await http.get(`/me/teams/${encodeURIComponent(team)}/applications/${encodeURIComponent(id)}`)
    ).data.data
  },
}
