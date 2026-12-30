import { http } from '../../../api/http'
import type { SubmissionSnapshot } from '../submissions/api'

export interface RecruitmentReviewItem {
  id: string
  teamId: string
  scopeId: string
  name: string
  submittedVersion: number
  reviewVersion: number
  claimed: boolean
  createdAt: string
}
export interface RecruitmentReviewPage {
  items: RecruitmentReviewItem[]
  page: number
  size: number
  total: number
}
export interface RecruitmentReviewDetail {
  snapshot: SubmissionSnapshot
  reviewVersion: number
  claimedAt: string
}
export interface RecruitmentReadiness {
  submissionId: string
  reviewVersion: number
  teamVersion: number
  evaluatedAt: string
  automaticChecksPassed: boolean
  manualChecksRequired: boolean
  issues: string[]
}
export interface RecruitmentApprovalInput {
  reason: string
  checks: {
    sourceChecked: boolean
    eligibilityChecked: boolean
    positionsChecked: boolean
    contentSafetyChecked: boolean
  }
}
export interface RecruitmentApprovalReceipt {
  id: string
  reviewVersion: number
  teamVersion: number
  state: string
}
const root = '/admin/team-recruitment-submissions'
export const recruitmentReviewApi = {
  async approve(
    id: string,
    body: RecruitmentApprovalInput & { expectedVersion: number },
    key: string,
  ): Promise<RecruitmentApprovalReceipt> {
    return (
      await http.post(`${root}/${encodeURIComponent(id)}/approve`, body, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
  },
  async readiness(id: string): Promise<RecruitmentReadiness> {
    return (await http.get(`${root}/${encodeURIComponent(id)}/readiness`)).data.data
  },
  async reject(
    id: string,
    body: { expectedVersion: number; reason: string },
    key: string,
  ): Promise<{ id: string; reviewVersion: number; state: string }> {
    return (
      await http.post(`${root}/${encodeURIComponent(id)}/reject`, body, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
  },
  async queue(page: number): Promise<RecruitmentReviewPage> {
    return (await http.get(root, { params: { page, size: 20 } })).data.data
  },
  async claim(
    id: string,
    body: { expectedVersion: number },
    key: string,
  ): Promise<{
    id: string
    reviewVersion: number
    state: string
    claimed: boolean
  }> {
    return (
      await http.post(`${root}/${encodeURIComponent(id)}/claim`, body, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
  },
  async detail(id: string): Promise<RecruitmentReviewDetail> {
    return (await http.get(`${root}/${encodeURIComponent(id)}`)).data.data
  },
}
