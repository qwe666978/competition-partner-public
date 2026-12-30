export interface PublicRecruitmentItem {
  id: string
  scopeId: string
  competitionRevisionId: string
  recruitmentVersion: number
  name: string
  goal: string
  capacity: number
  memberCount: number
  recruitmentDeadline: string
  cooperationMode: string
  cityText: string | null
  approvedAt: string
}
export interface PublicRecruitmentPage {
  items: PublicRecruitmentItem[]
  page: number
  size: number
  total: number
}
export interface PublicRecruitmentDetail {
  team: PublicRecruitmentItem
  captainPositionCode: string
  gameContext?: { gameName: string; platformName: string | null; regionName: string | null }
  positions: {
    code: string
    title: string
    targetCount: number
    requirementsText: string | null
    esportsRequirement?: import('../../matching/esports/api').Requirement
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
