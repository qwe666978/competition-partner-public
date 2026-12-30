import { http } from '../../../api/http'
import type { RequestStatus } from '../requestFilters'
export interface Application {
  id: string
  teamId: string
  scopeId: string
  recruitmentVersion: number
  positionCode: string
  message: string
  state: string
  version: number
  createdAt: string
  expiresAt: string
  deadlinePassed: boolean
  recruitmentAvailable: boolean
  recruitmentCurrent: boolean
  closedAt: string | null
  closeReason: string | null
}
export interface Receipt {
  id: string
  teamId: string
  version: number
  state: string
}
export const applicationApi = {
  async submit(
    team: string,
    body: {
      expectedRecruitmentVersion: number
      positionCode: string
      message: string
      eligibilityAcknowledged: boolean
    },
    key: string,
  ): Promise<Receipt> {
    return (
      await http.post(`/teams/${encodeURIComponent(team)}/applications`, body, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
  },
  async list(
    page: number,
    status: RequestStatus = 'ALL',
  ): Promise<{ items: Application[]; page: number; size: number; total: number }> {
    return (
      await http.get('/me/team-applications', {
        params: { page, size: 20, ...(status === 'ALL' ? {} : { status }) },
      })
    ).data.data
  },
  async detail(id: string): Promise<Application> {
    return (await http.get(`/me/team-applications/${encodeURIComponent(id)}`)).data.data
  },
  async withdraw(
    id: string,
    body: { expectedVersion: number; reason: string },
    key: string,
  ): Promise<Receipt> {
    return (
      await http.post(`/me/team-applications/${encodeURIComponent(id)}/withdraw`, body, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
  },
}
export const applicationLabel = (state: string) =>
  ({
    PENDING: '待处理意向',
    WITHDRAWN: '已撤回',
    REJECTED: '已拒绝',
    ACCEPTED: '站内已入队',
    INVALIDATED: '已失效',
  })[state] ?? '状态待确认'
