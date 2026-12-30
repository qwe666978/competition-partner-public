import { http } from '../../../api/http'
import type { MatchingTags } from '../matching-tags/tags'
import type { TeamSchedule } from '../schedule/model'
import type { CooperationMode } from '../position-cooperation/model'
import type { TimeRequirement } from '../position-time/model'
import type { LocationRequirement } from '../position-location/model'
export interface SubmissionReceipt {
  id: string
  teamId: string
  teamVersion: number
  state: string
}
export interface SubmissionItem {
  id: string
  submittedVersion: number
  state: string
  createdAt: string
  closedAt: string | null
}
export interface SubmissionPage {
  items: SubmissionItem[]
  page: number
  size: number
  total: number
}
export interface SubmissionSnapshot extends SubmissionItem {
  gameRegionRequirement?: import('../game-region/model').RegionRule
  gamePlatformRequirement?: import('../game-platform/model').PlatformRule
  gameRequirement?: import('../game/model').GameRule
  sportVenueRequirement?: import('../sport-venues/model').Rule
  sportRequirement?: import('../sport/model').SportRule
  schedule: TeamSchedule
  matching: MatchingTags
  teamId: string
  scopeId: string
  competitionRevisionId: string
  name: string
  goal: string
  capacity: number
  recruitmentDeadline: string
  cooperationMode: string
  cityText: string | null
  captainPositionCode: string
  closeReason: string | null
  positions: {
    sportPositionRequirement?: import('../position-sport/model').PositionSportRule
    esportsRequirement?: import('../../matching/esports/api').Requirement
    sportLevelRequirement?: import('../position-sport-level/model').Rule
    experienceRequirement: import('../position-experience/model').ExperienceRule
    locationRequirement: LocationRequirement
    cooperationRequirement: CooperationMode
    timeRequirement: TimeRequirement
    id: string
    code: string
    title: string
    targetCount: number
    requirementsText: string | null
    skills: {
      skillId: string
      name: string
      domain: string
      requiredLevel: number
      importance: number
      hardRequired: boolean
    }[]
  }[]
}
const path = (team: string) => `/me/teams/${encodeURIComponent(team)}/recruitment-submissions`
export const submissionLabel = (state: string) =>
  ({
    PENDING: '待处理',
    WITHDRAWN: '已撤回',
    CANCELLED: '已取消',
    REJECTED: '已驳回',
    APPROVED: '审核通过',
  })[state] ?? '状态待确认'
export const submissionApi = {
  async list(team: string, page: number): Promise<SubmissionPage> {
    return (await http.get(path(team), { params: { page, size: 20 } })).data.data
  },
  async detail(team: string, id: string): Promise<SubmissionSnapshot> {
    return (await http.get(`${path(team)}/${encodeURIComponent(id)}`)).data.data
  },
  async submit(
    team: string,
    body: { expectedVersion: number; eligibilityAcknowledged: boolean },
    key: string,
  ): Promise<SubmissionReceipt> {
    return (await http.post(path(team), body, { headers: { 'Idempotency-Key': key } })).data.data
  },
  async withdraw(
    team: string,
    id: string,
    body: { expectedVersion: number; reason: string },
    key: string,
  ): Promise<SubmissionReceipt> {
    return (
      await http.post(`${path(team)}/${encodeURIComponent(id)}/withdraw`, body, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
  },
}
