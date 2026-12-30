import { ApiError, http } from '../../api/http'
import { validWindowId } from './window-api'
import { validAppealReason } from './appeal-api'
export const decisionPolicy = 'REVIEW_APPEAL_DECISION_V1' as const
export type DecisionOutcome = 'KEEP_RULES' | 'HIDE_RECEIVED'
export interface DecisionBody {
  policyVersion: typeof decisionPolicy
  outcome: DecisionOutcome
  explanation: string
  confirmed: true
}
export interface PartyDecision {
  outcome: DecisionOutcome
  explanation: string
  decidedAt: string
}
export interface DecisionReceipt {
  id: string
  policyVersion: typeof decisionPolicy
  outcome: DecisionOutcome
  decidedAt: string
}
export const outcomeLabels = {
  KEEP_RULES: '维持现有展示规则',
  HIDE_RECEIVED: '停止该方向五维向被评价者展示',
}
const invalid = () =>
  new ApiError(502, {
    code: 'APPEAL_DECISION_CONTRACT_INVALID',
    message: '结案结果或回执无法完整核对，请重新读取。',
  })
const badInput = () =>
  new ApiError(400, {
    code: 'INVALID_REQUEST',
    message: '请核对任务、结案结果、双方可见说明与明确确认。',
  })
function outcome(v: unknown): v is DecisionOutcome {
  return v === 'KEEP_RULES' || v === 'HIDE_RECEIVED'
}
export function validDecisionExplanation(v: unknown): v is string {
  return validAppealReason(v) && Array.from(v).length <= 1000
}
function time(v: unknown): string {
  if (
    typeof v !== 'string' ||
    !/^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(?:\.\d{1,9})?Z$/.test(v) ||
    !Number.isFinite(Date.parse(v)) ||
    new Date(v).toISOString().slice(0, 19) !== v.slice(0, 19)
  )
    throw invalid()
  return v
}
export function projectDecision(v: unknown): PartyDecision {
  const r = v as PartyDecision | null
  if (!r || !outcome(r.outcome) || !validDecisionExplanation(r.explanation)) throw invalid()
  return { outcome: r.outcome, explanation: r.explanation, decidedAt: time(r.decidedAt) }
}
export function projectDecisionReceipt(
  v: unknown,
  id: string,
  expected: DecisionOutcome,
): DecisionReceipt {
  const r = v as DecisionReceipt | null
  if (!r || r.id !== id || r.policyVersion !== decisionPolicy || r.outcome !== expected)
    throw invalid()
  return { id, policyVersion: decisionPolicy, outcome: expected, decidedAt: time(r.decidedAt) }
}
function root(team: string, other: string) {
  if (!validWindowId(team) || !validWindowId(other)) throw badInput()
  return `/me/teams/${team}`
}
export const appealDecisionApi = {
  async received(team: string, author: string) {
    return projectDecision(
      (
        await http.get<{ data: unknown }>(
          `${root(team, author)}/received-reviews/${author}/appeal/decision`,
        )
      ).data.data,
    )
  },
  async authored(team: string, target: string) {
    return projectDecision(
      (await http.get<{ data: unknown }>(`${root(team, target)}/reviews/${target}/appeal-decision`))
        .data.data,
    )
  },
  async decide(id: string, body: DecisionBody, key: string) {
    if (
      !/^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(id) ||
      body.policyVersion !== decisionPolicy ||
      !outcome(body.outcome) ||
      !validDecisionExplanation(body.explanation) ||
      body.confirmed !== true ||
      !/^[A-Za-z0-9_-]{16,100}$/.test(key)
    )
      throw badInput()
    const payload: DecisionBody = {
      policyVersion: decisionPolicy,
      outcome: body.outcome,
      explanation: body.explanation,
      confirmed: true,
    }
    return projectDecisionReceipt(
      (
        await http.post<{ data: unknown }>(`/admin/review-appeal-tasks/${id}/decision`, payload, {
          headers: { 'Idempotency-Key': key },
        })
      ).data.data,
      id,
      payload.outcome,
    )
  },
}
