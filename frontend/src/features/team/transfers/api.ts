import { http } from '../../../api/http'
export interface Transfer {
  id: string
  teamId: string
  fromUserId: string
  toUserId: string
  fromMembershipId: string
  toMembershipId: string
  state: string
  version: number
  message: string
  createdAt: string
  expiresAt: string
  deadlinePassed: boolean
  contextValid: boolean
  closedAt: string | null
  closeReason: string | null
}
export interface Receipt {
  id: string
  teamId: string
  version: number
  state: string
  teamVersion?: number
}
export const transferLabel = (state: string) =>
  ({
    PENDING: '待回应',
    ACCEPTED: '已接受',
    WITHDRAWN: '已撤回',
    REJECTED: '已拒绝',
    EXPIRED: '已到期',
    INVALIDATED: '已失效',
  })[state] ?? '状态待确认'
export const transferApi = {
  async list(
    page: number,
  ): Promise<{ items: Transfer[]; page: number; size: number; total: number }> {
    return (await http.get('/me/captain-transfers', { params: { page, size: 20 } })).data.data
  },
  async detail(id: string): Promise<Transfer> {
    return (await http.get(`/me/captain-transfers/${encodeURIComponent(id)}`)).data.data
  },
  async create(
    team: string,
    body: { expectedTeamVersion: number; targetMembershipId: string; message: string },
    key: string,
  ): Promise<Receipt> {
    return (
      await http.post(`/me/teams/${encodeURIComponent(team)}/captain-transfers`, body, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
  },
  async respond(
    id: string,
    action: 'accept' | 'reject' | 'withdraw',
    body: {
      expectedVersion: number
      reason: string
      expectedTeamVersion?: number
      confirmed?: boolean
    },
    key: string,
  ): Promise<Receipt> {
    return (
      await http.post(`/me/captain-transfers/${encodeURIComponent(id)}/${action}`, body, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
  },
}
