import { ApiError, http } from '../../api/http'

export type ReviewDecision = 'APPROVED' | 'REJECTED'
export interface ReviewConclusion {
  decision: ReviewDecision
  note: string
  sourceType: 'MATERIAL_REVIEW'
  reviewedAt: string
}
export interface DecisionInput {
  expectedRequestVersion: number
  decision: ReviewDecision
  note: string
}
export const reviewStatusLabels = {
  PENDING: '待审申请',
  WITHDRAWN: '已撤回申请',
  APPROVED: '材料审核通过',
  REJECTED: '材料审核驳回',
} as const
export const validDecisionNote = (note: string) =>
  [...note.trim()].length >= 1 &&
  [...note.trim()].length <= 1000 &&
  [...note].every((character) => {
    const code = character.codePointAt(0)!
    return (code >= 32 || code === 9 || code === 10) && (code < 127 || code > 159)
  })
const invalid = () =>
  new ApiError(502, {
    code: 'EVIDENCE_DECISION_CONTRACT_INVALID',
    message: '审核结论或回执无法完整核对，请重新读取。',
  })
export function projectConclusion(value: unknown, status: string): ReviewConclusion | null {
  if (!['APPROVED', 'REJECTED'].includes(status)) {
    if (value !== null) throw invalid()
    return null
  }
  const c = value as ReviewConclusion | null
  if (
    !c ||
    c.decision !== status ||
    typeof c.note !== 'string' ||
    !validDecisionNote(c.note) ||
    c.sourceType !== 'MATERIAL_REVIEW' ||
    typeof c.reviewedAt !== 'string' ||
    !/Z$/.test(c.reviewedAt) ||
    !Number.isFinite(Date.parse(c.reviewedAt))
  )
    throw invalid()
  return {
    decision: c.decision,
    note: c.note,
    sourceType: c.sourceType,
    reviewedAt: c.reviewedAt,
  }
}
export async function submitEvidenceDecision(id: string, input: DecisionInput, key: string) {
  const r = (
    await http.post<{
      data: { requestId: string; requestVersion: number; status: string; recordedAt: string }
    }>(`/admin/evidence-review-tasks/${encodeURIComponent(id)}/decision`, input, {
      headers: { 'Idempotency-Key': key },
    })
  ).data.data
  if (
    !r ||
    r.requestId !== id ||
    !Number.isSafeInteger(r.requestVersion) ||
    r.requestVersion !== input.expectedRequestVersion + 1 ||
    r.status !== input.decision ||
    typeof r.recordedAt !== 'string' ||
    !/Z$/.test(r.recordedAt) ||
    !Number.isFinite(Date.parse(r.recordedAt))
  )
    throw invalid()
  return { requestId: r.requestId, requestVersion: r.requestVersion, status: input.decision }
}
