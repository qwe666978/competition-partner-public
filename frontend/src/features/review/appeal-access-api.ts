import { ApiError, http } from '../../api/http'
import { validWindowId } from './window-api'
import { validAppealReason } from './appeal-api'
import { projectScores, type Scores } from './private-api'
export const accessPolicy = 'REVIEW_APPEAL_ACCESS_V1' as const
export const accessNotice = '仅供本次获授权申诉审核；站内成员历史和五维不证明官方报名、参赛或获奖。'
export interface Authorization {
  policyVersion: typeof accessPolicy
  allowReview: boolean
  version: number
}
export interface AuthorizationBody {
  policyVersion: typeof accessPolicy
  allowReview: boolean
  expectedVersion: number
  confirmed: true
}
export interface AppealTask {
  id: string
  submittedAt: string
  state: 'UNCLAIMED' | 'CLAIMED'
}
export type TaskScope = 'UNCLAIMED' | 'MINE'
export interface TaskPage {
  items: AppealTask[]
  total: number
  page: number
  size: number
}
export interface ClaimReceipt {
  id: string
  state: 'CLAIMED'
  claimedAt: string
}
export interface TaskDetail {
  task: AppealTask
  reason: string
  scores: Scores
  memberFacts: {
    policyVersion: 'P10_V1'
    sameTeamHistoryRecorded: true
    minimumOverlapSatisfied: true
  }
  notice: typeof accessNotice
}
const uuid = (v: unknown): v is string =>
  typeof v === 'string' && /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(v)
const invalid = () =>
  new ApiError(502, {
    code: 'APPEAL_ACCESS_CONTRACT_INVALID',
    message: '申诉审核响应无法完整核对，请重新读取。',
  })
const inputError = () =>
  new ApiError(400, { code: 'INVALID_REQUEST', message: '请核对申诉对象、选择、确认和操作信息。' })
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
export function projectAuthorization(value: unknown): Authorization {
  const v = value as Authorization | null
  if (
    !v ||
    v.policyVersion !== accessPolicy ||
    typeof v.allowReview !== 'boolean' ||
    !Number.isSafeInteger(v.version) ||
    v.version < 0 ||
    (v.version === 0 && v.allowReview)
  )
    throw invalid()
  return { policyVersion: accessPolicy, allowReview: v.allowReview, version: v.version }
}
export function projectTask(value: unknown): AppealTask {
  const v = value as AppealTask | null
  if (!v || !uuid(v.id) || !['UNCLAIMED', 'CLAIMED'].includes(v.state)) throw invalid()
  return { id: v.id, submittedAt: time(v.submittedAt), state: v.state }
}
export function projectTaskPage(value: unknown, scope: TaskScope, page: number): TaskPage {
  const v = value as TaskPage | null
  if (
    !v ||
    !Array.isArray(v.items) ||
    !Number.isSafeInteger(v.total) ||
    v.total < 0 ||
    v.page !== page ||
    v.size !== 20 ||
    v.items.length > 20 ||
    v.items.length > v.total
  )
    throw invalid()
  const items = v.items.map(projectTask)
  if (
    new Set(items.map((t) => t.id)).size !== items.length ||
    items.some((t) => t.state !== (scope === 'MINE' ? 'CLAIMED' : 'UNCLAIMED'))
  )
    throw invalid()
  return { items, total: v.total, page, size: 20 }
}
export function projectTaskDetail(value: unknown): TaskDetail {
  const v = value as TaskDetail | null
  if (
    !v ||
    !validAppealReason(v.reason) ||
    v.notice !== accessNotice ||
    v.memberFacts?.policyVersion !== 'P10_V1' ||
    v.memberFacts.sameTeamHistoryRecorded !== true ||
    v.memberFacts.minimumOverlapSatisfied !== true
  )
    throw invalid()
  const task = projectTask(v.task)
  if (task.state !== 'CLAIMED') throw invalid()
  return {
    task,
    reason: v.reason,
    scores: projectScores(v.scores),
    memberFacts: {
      policyVersion: 'P10_V1',
      sameTeamHistoryRecorded: true,
      minimumOverlapSatisfied: true,
    },
    notice: accessNotice,
  }
}
function own(team: string, author: string) {
  if (!validWindowId(team) || !validWindowId(author)) throw inputError()
  return `/me/teams/${team}/received-reviews/${author}/appeal/review-authorization`
}
function taskPath(id: string) {
  if (!uuid(id)) throw inputError()
  return `/admin/review-appeal-tasks/${id}`
}
function keyCheck(key: string) {
  if (!/^[A-Za-z0-9_-]{16,100}$/.test(key)) throw inputError()
}
export const appealAccessApi = {
  async authorization(team: string, author: string) {
    return projectAuthorization((await http.get<{ data: unknown }>(own(team, author))).data.data)
  },
  async save(team: string, author: string, body: AuthorizationBody, key: string) {
    keyCheck(key)
    if (
      body.policyVersion !== accessPolicy ||
      typeof body.allowReview !== 'boolean' ||
      body.confirmed !== true ||
      !Number.isSafeInteger(body.expectedVersion) ||
      body.expectedVersion < 0 ||
      body.expectedVersion >= Number.MAX_SAFE_INTEGER
    )
      throw inputError()
    const payload: AuthorizationBody = {
      policyVersion: accessPolicy,
      expectedVersion: body.expectedVersion,
      allowReview: body.allowReview,
      confirmed: true,
    }
    const r = projectAuthorization(
      (
        await http.post<{ data: unknown }>(own(team, author), payload, {
          headers: { 'Idempotency-Key': key },
        })
      ).data.data,
    )
    if (r.version !== payload.expectedVersion + 1 || r.allowReview !== payload.allowReview)
      throw invalid()
    return r
  },
  async queue(scope: TaskScope, page: number) {
    if (
      !['UNCLAIMED', 'MINE'].includes(scope) ||
      !Number.isInteger(page) ||
      page < 1 ||
      page > 1000000
    )
      throw inputError()
    return projectTaskPage(
      (
        await http.get<{ data: unknown }>('/admin/review-appeal-tasks', {
          params: { scope, page, size: 20 },
        })
      ).data.data,
      scope,
      page,
    )
  },
  async claim(id: string, key: string): Promise<ClaimReceipt> {
    keyCheck(key)
    const v = (
      await http.post<{ data: ClaimReceipt }>(
        taskPath(id) + '/claim',
        { policyVersion: accessPolicy, confirmed: true },
        { headers: { 'Idempotency-Key': key } },
      )
    ).data.data
    if (!v || v.id !== id || v.state !== 'CLAIMED') throw invalid()
    return { id, state: 'CLAIMED', claimedAt: time(v.claimedAt) }
  },
  async detail(id: string) {
    const d = projectTaskDetail((await http.get<{ data: unknown }>(taskPath(id))).data.data)
    if (d.task.id !== id) throw invalid()
    return d
  },
}
