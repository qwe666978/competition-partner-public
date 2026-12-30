import { http } from '../../../api/http'
import type { Team, TeamReceipt, CreateTeam } from '../api'
export interface SkillRequirement {
  skillId: number
  requiredLevel: number
  importance: number
  hardRequired: boolean
}
export interface Position {
  code: string
  title: string
  targetCount: number
  requirementsText: string | null
  skills: SkillRequirement[]
}
export interface RecruitmentDraft {
  team: Team
  cooperationMode: string | null
  cityText: string | null
  captainPositionCode: string | null
  positions: (Position & { id: string; memberCount: number })[]
  omittedPositions?: (Position & { id: string; memberCount: number })[]
}
export interface RecruitmentSave {
  expectedVersion: number
  content: CreateTeam
  cooperationMode: string
  cityText: string | null
  captainPositionCode: string
  positions: Position[]
  omittedPositionCodes?: string[]
}
export const recruitmentApi = {
  async read(id: string): Promise<RecruitmentDraft> {
    return (await http.get(`/me/teams/${encodeURIComponent(id)}/recruitment-draft`)).data.data
  },
  async save(id: string, body: RecruitmentSave, key: string): Promise<TeamReceipt> {
    return (
      await http.put(`/me/teams/${encodeURIComponent(id)}/recruitment-draft`, body, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
  },
}
