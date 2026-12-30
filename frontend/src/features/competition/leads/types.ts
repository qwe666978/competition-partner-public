export type LeadStatus = 'SUBMITTED' | 'IN_REVIEW' | 'RESOLVED' | 'REJECTED'
export interface LeadItem {
  id: string
  sourceHost: string
  status: LeadStatus
  version: number
  createdAt: string
  assignedToMe: boolean
}
export interface LeadPage {
  items: LeadItem[]
  page: number
  size: number
  total: number
}
export interface LeadDetail {
  id: string
  sourceUrl: string
  sourceHost: string
  note: string
  status: LeadStatus
  version: number
  resolutionNote: string | null
  resolvedScopeId: string | null
  resolvedAvailable: boolean
  createdAt: string
  claimedAt: string | null
  resolvedAt: string | null
  events: { action: string; version: number; createdAt: string }[]
}
export interface LeadDecision {
  expectedVersion: number
  outcome: 'RESOLVED' | 'REJECTED'
  resolvedScopeId: string | null
  resolutionNote: string
}
export interface LeadReceipt {
  id: string
  version: number
  status: LeadStatus
}
export const leadLabel = (state: string) =>
  ({
    SUBMITTED: '待处理',
    IN_REVIEW: '处理中',
    RESOLVED: '已关联赛事',
    REJECTED: '未采纳',
    CLAIMED: '已领取',
  })[state] ?? '状态待确认'
