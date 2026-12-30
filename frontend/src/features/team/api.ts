import { http } from '../../api/http'
export interface Team {
  id: string
  scopeId: string
  competitionRevisionId: string
  creationCompetitionRevisionId?: string
  categoryCode?: string
  name: string
  goal: string
  capacity: number
  recruitmentDeadline: string
  reviewStatus: string
  recruitmentStatus: string
  lifecycle: string
  version: number
  memberCount: number
  createdAt: string
  endedAt: string | null
  endReason: string | null
}
export interface TeamReceipt {
  id: string
  version: number
  lifecycle: string
}
export interface CreateTeam {
  expectedCompetitionRevisionId: number
  name: string
  goal: string
  capacity: number
  recruitmentDeadline: string
  eligibilityAcknowledged: boolean
}
export const teamApi = {
  async reviseRecruitment(
    id: string,
    body: { expectedVersion: number },
    key: string,
  ): Promise<{ teamId: string; version: number; baseSubmissionId: string }> {
    return (
      await http.post(`/me/teams/${encodeURIComponent(id)}/recruitment-draft/revise`, body, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
  },
  async complete(
    id: string,
    body: { expectedVersion: number; reason: string; confirmed: true },
    key: string,
  ): Promise<TeamReceipt> {
    return (
      await http.post(`/me/teams/${encodeURIComponent(id)}/complete`, body, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
  },
  async closeRecruitment(
    id: string,
    body: { expectedVersion: number; reason: string },
    key: string,
  ): Promise<{ id: string; version: number; recruitmentStatus: string }> {
    return (
      await http.post(`/me/teams/${encodeURIComponent(id)}/close-recruitment`, body, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
  },
  async list(page: number): Promise<{ items: Team[]; page: number; size: number; total: number }> {
    return (await http.get('/me/teams', { params: { page, size: 20 } })).data.data
  },
  async detail(id: string): Promise<Team> {
    return (await http.get(`/me/teams/${encodeURIComponent(id)}`)).data.data
  },
  async create(id: string, body: CreateTeam, key: string): Promise<TeamReceipt> {
    return (
      await http.post(`/competitions/${encodeURIComponent(id)}/teams`, body, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
  },
  async dissolve(
    id: string,
    body: { expectedVersion: number; reason: string },
    key: string,
  ): Promise<TeamReceipt> {
    return (
      await http.post(`/me/teams/${encodeURIComponent(id)}/dissolve`, body, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
  },
}
