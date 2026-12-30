import { http } from '../../../api/http'
import type { RequestStatus } from '../requestFilters'
import type { InvitationDirection } from './filters'
export interface Settings {
  enabled: boolean
  version: number
}
export interface Invitation {
  id: string
  teamId: string
  scopeId: string
  inviterId: string
  targetUserId: string
  currentCaptainId: string
  recruitmentVersion: number
  positionCode: string
  message: string
  state: string
  version: number
  createdAt: string
  expiresAt: string
  deadlinePassed: boolean
  recruitmentAvailable: boolean
  originalCaptainCurrent: boolean
  closedAt: string | null
  closeReason: string | null
}
export interface Receipt {
  id: string
  teamId: string
  version: number
  state: string
}
export interface Create {
  targetUserId: string
  expectedRecruitmentVersion: number
  positionCode: string
  message: string
  eligibilityAcknowledged: boolean
}
export interface Response {
  expectedVersion: number
  reason: string
  expectedRecruitmentVersion?: number
  eligibilityAcknowledged?: boolean
  confirmed?: boolean
}
const path = (id: string) => `/me/team-invitations/${encodeURIComponent(id)}`
export const invitationApi = {
  async settings(): Promise<Settings> {
    return (await http.get('/me/invitation-settings')).data.data
  },
  async saveSettings(body: { expectedVersion: number; enabled: boolean }): Promise<Settings> {
    return (await http.put('/me/invitation-settings', body)).data.data
  },
  async list(
    page: number,
    status: RequestStatus = 'ALL',
    direction: InvitationDirection = 'ALL',
  ): Promise<{ items: Invitation[]; page: number; size: number; total: number }> {
    return (
      await http.get('/me/team-invitations', {
        params: {
          page,
          size: 20,
          ...(status === 'ALL' ? {} : { status }),
          ...(direction === 'ALL' ? {} : { direction }),
        },
      })
    ).data.data
  },
  async detail(id: string): Promise<Invitation> {
    return (await http.get(path(id))).data.data
  },
  async create(id: string, body: Create, key: string): Promise<Receipt> {
    return (
      await http.post(`/me/teams/${encodeURIComponent(id)}/invitations`, body, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
  },
  async respond(
    id: string,
    action: 'accept' | 'reject' | 'withdraw',
    body: Response,
    key: string,
  ): Promise<Receipt> {
    return (await http.post(`${path(id)}/${action}`, body, { headers: { 'Idempotency-Key': key } }))
      .data.data
  },
}
export const invitationLabel = (s: string) =>
  ({
    PENDING: '待回应',
    ACCEPTED: '已接受',
    REJECTED: '已拒绝',
    WITHDRAWN: '已撤回',
    INVALIDATED: '已失效',
    EXPIRED: '已到期',
  })[s] ?? '状态待确认'
