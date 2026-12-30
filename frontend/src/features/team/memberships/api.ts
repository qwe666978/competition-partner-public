import { http } from '../../../api/http'

export interface Membership {
  membershipId: string
  teamId: string
  scopeId: string
  positionId: string | null
  roleSnapshot: string
  currentCaptain: boolean
  lifecycle: string
  teamVersion: number
  state: string
  joinedAt: string
  leftAt: string | null
  endReason: string | null
}
export interface Page<T> {
  items: T[]
  page: number
  size: number
  total: number
}
export interface Member {
  membershipId: string
  userId: string
  nickname: string
  role: string
  positionId: string | null
  joinedAt: string
}
export interface Roster extends Page<Member> {
  teamId: string
  teamVersion: number
  canManageMembers: boolean
}
export type ExitReason = 'SCHEDULE_CHANGED' | 'GOAL_CHANGED' | 'OTHER'
export interface LeaveBody {
  expectedTeamVersion: number
  reasonCode: ExitReason
}
export const exitReasons: { code: ExitReason; label: string }[] = [
  { code: 'SCHEDULE_CHANGED', label: '可投入时间变化' },
  { code: 'GOAL_CHANGED', label: '合作目标变化' },
  { code: 'OTHER', label: '其他个人原因' },
]
export const membershipLabel = (state: string) =>
  ({ ACTIVE: '在队', EXITED: '已退出', ENDED: '合作已结束', REMOVED: '已被移除' })[state] ??
  '状态待确认'
export const membershipApi = {
  async remove(
    team: string,
    membership: string,
    body: { expectedTeamVersion: number; reason: string },
    key: string,
  ): Promise<{ membershipId: string; teamId: string; teamVersion: number; state: string }> {
    return (
      await http.post(
        `/me/teams/${encodeURIComponent(team)}/memberships/${encodeURIComponent(membership)}/remove`,
        body,
        { headers: { 'Idempotency-Key': key } },
      )
    ).data.data
  },
  async list(page: number): Promise<Page<Membership>> {
    return (await http.get('/me/team-memberships', { params: { page, size: 20 } })).data.data
  },
  async detail(id: string): Promise<Membership> {
    return (await http.get(`/me/team-memberships/${encodeURIComponent(id)}`)).data.data
  },
  async roster(team: string, page: number): Promise<Roster> {
    return (
      await http.get(`/me/teams/${encodeURIComponent(team)}/members`, {
        params: { page, size: 20 },
      })
    ).data.data
  },
  async leave(
    id: string,
    body: LeaveBody,
    key: string,
  ): Promise<{
    membershipId: string
    teamId: string
    teamVersion: number
    state: string
  }> {
    return (
      await http.post(`/me/team-memberships/${encodeURIComponent(id)}/leave`, body, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
  },
}
