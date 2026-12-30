import { ApiError, http } from '../../api/http'
import { validWindowId } from './window-api'
export const dimensions = [
  'completion',
  'communication',
  'punctuality',
  'collaboration',
  'responsibility',
] as const
export type Scores = Record<(typeof dimensions)[number], number>
export const scoreLabels = {
  completion: '工作完成度',
  communication: '沟通能力',
  punctuality: '时间观念',
  collaboration: '团队协作',
  responsibility: '责任心',
}
export interface ReviewBody {
  policyVersion: 'P10_V1'
  confirmed: true
  scores: Scores
  explanation: string | null
}
export interface OwnReview {
  policyVersion: 'P10_V1'
  submittedAt: string
  scores: Scores
  explanation: string | null
}
const invalid = () =>
  new ApiError(502, {
    code: 'PRIVATE_REVIEW_CONTRACT_INVALID',
    message: '私有评价或回执无法完整核对，请重新读取。',
  })
const invalidInput = () =>
  new ApiError(400, { code: 'INVALID_REQUEST', message: '请核对完整评分、说明和确认。' })
function instant(v: unknown): string {
  if (
    typeof v !== 'string' ||
    !/^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(?:\.\d{1,9})?Z$/.test(v) ||
    !Number.isFinite(Date.parse(v)) ||
    new Date(v).toISOString().slice(0, 19) !== v.slice(0, 19)
  )
    throw invalid()
  return v
}
export function validText(v: string) {
  return (
    Array.from(v).length <= 1000 &&
    !Array.from(v).some((c) => {
      const n = c.codePointAt(0)!
      return n >= 0xd800 && n <= 0xdfff
    })
  )
}
export function projectScores(v: unknown): Scores {
  const r = v as Scores | null
  if (!r || dimensions.some((k) => !Number.isInteger(r[k]) || r[k] < 1 || r[k] > 5)) throw invalid()
  return Object.fromEntries(dimensions.map((k) => [k, r[k]])) as Scores
}
export function projectOwn(v: unknown): OwnReview {
  const r = v as OwnReview | null
  if (
    !r ||
    r.policyVersion !== 'P10_V1' ||
    (r.explanation !== null && (typeof r.explanation !== 'string' || !validText(r.explanation)))
  )
    throw invalid()
  return {
    policyVersion: 'P10_V1',
    submittedAt: instant(r.submittedAt),
    scores: projectScores(r.scores),
    explanation: r.explanation,
  }
}
function path(team: string, target: string) {
  if (!validWindowId(team) || !validWindowId(target))
    throw new ApiError(400, { code: 'INVALID_REQUEST', message: '评价链接不正确。' })
  return `/me/teams/${team}/reviews/${target}`
}
export const privateApi = {
  async read(team: string, target: string) {
    return projectOwn((await http.get<{ data: unknown }>(path(team, target))).data.data)
  },
  async submit(team: string, target: string, body: ReviewBody, key: string) {
    let validatedScores: Scores
    try {
      validatedScores = projectScores(body.scores)
    } catch {
      throw invalidInput()
    }
    const payload: ReviewBody = {
      policyVersion: 'P10_V1',
      confirmed: true,
      scores: validatedScores,
      explanation: body.explanation,
    }
    if (
      body.policyVersion !== 'P10_V1' ||
      body.confirmed !== true ||
      (payload.explanation !== null &&
        (typeof payload.explanation !== 'string' || !validText(payload.explanation)))
    )
      throw invalidInput()
    const r = (
      await http.post<{ data: { submitted: boolean; policyVersion: string; submittedAt: string } }>(
        path(team, target),
        payload,
        { headers: { 'Idempotency-Key': key } },
      )
    ).data.data
    if (!r || r.submitted !== true || r.policyVersion !== 'P10_V1') throw invalid()
    return {
      submitted: true as const,
      policyVersion: 'P10_V1' as const,
      submittedAt: instant(r.submittedAt),
    }
  },
}
