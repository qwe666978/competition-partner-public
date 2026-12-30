import { ApiError, http } from '../../api/http'
import { validWindowId } from './window-api'
export const appealPolicy = 'REVIEW_APPEAL_SUBMIT_V1' as const
export const appealWindowPolicy = 'REVIEW_APPEAL_WINDOW_V1' as const
export interface AppealWindow {
  state: 'NOT_RECORDED' | 'NOT_YET_OPEN' | 'PERIOD_OPEN' | 'PERIOD_CLOSED'
  policyVersion: typeof appealWindowPolicy
  firstDisplayedAt: string | null
  closesAt: string | null
  submissionAvailable: boolean
}
export interface AppealBody {
  policyVersion: typeof appealPolicy
  confirmed: true
  reason: string
}
export interface AppealReceipt {
  id: string
  state: 'SUBMITTED'
  policyVersion: typeof appealPolicy
  submittedAt: string
}
export interface OwnAppeal extends AppealReceipt {
  reason: string
}
const invalid = () =>
  new ApiError(502, {
    code: 'REVIEW_APPEAL_CONTRACT_INVALID',
    message: '申诉资料或回执无法完整核对，请重新读取。',
  })
function instant(v: unknown): bigint {
  if (typeof v !== 'string' || !/^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(?:\.\d{1,9})?Z$/.test(v))
    throw invalid()
  const ms = Date.parse(v)
  if (!Number.isFinite(ms) || new Date(ms).toISOString().slice(0, 19) !== v.slice(0, 19))
    throw invalid()
  return (
    BigInt(Math.floor(ms / 1000)) * 1000000000n +
    BigInt((v.match(/\.(\d+)Z$/)?.[1] ?? '').padEnd(9, '0'))
  )
}
export function validAppealReason(v: unknown): v is string {
  const javaWhitespace = (n: number) =>
    (n >= 9 && n <= 13) ||
    (n >= 28 && n <= 32) ||
    n === 0x1680 ||
    (n >= 0x2000 && n <= 0x2006) ||
    (n >= 0x2008 && n <= 0x200a) ||
    n === 0x2028 ||
    n === 0x2029 ||
    n === 0x205f ||
    n === 0x3000
  return (
    typeof v === 'string' &&
    Array.from(v).length >= 1 &&
    Array.from(v).length <= 2000 &&
    !Array.from(v).every((c) => javaWhitespace(c.codePointAt(0)!)) &&
    !Array.from(v).some((c) => {
      const n = c.codePointAt(0)!
      return n >= 0xd800 && n <= 0xdfff
    })
  )
}
export function projectAppealWindow(value: unknown): AppealWindow {
  const v = value as AppealWindow | null
  if (
    !v ||
    v.policyVersion !== appealWindowPolicy ||
    !['NOT_RECORDED', 'NOT_YET_OPEN', 'PERIOD_OPEN', 'PERIOD_CLOSED'].includes(v.state) ||
    typeof v.submissionAvailable !== 'boolean' ||
    (v.submissionAvailable && v.state !== 'PERIOD_OPEN')
  )
    throw invalid()
  if (v.state === 'NOT_RECORDED') {
    if (v.firstDisplayedAt !== null || v.closesAt !== null) throw invalid()
  } else if (instant(v.closesAt) - instant(v.firstDisplayedAt) !== 1209600000000000n)
    throw invalid()
  return {
    state: v.state,
    policyVersion: appealWindowPolicy,
    firstDisplayedAt: v.firstDisplayedAt,
    closesAt: v.closesAt,
    submissionAvailable: v.submissionAvailable,
  }
}
export function projectAppealReceipt(value: unknown): AppealReceipt {
  const v = value as AppealReceipt | null
  if (
    !v ||
    typeof v.id !== 'string' ||
    !/^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/.test(v.id) ||
    v.state !== 'SUBMITTED' ||
    v.policyVersion !== appealPolicy
  )
    throw invalid()
  instant(v.submittedAt)
  return { id: v.id, state: 'SUBMITTED', policyVersion: appealPolicy, submittedAt: v.submittedAt }
}
export function projectOwnAppeal(value: unknown): OwnAppeal {
  const receipt = projectAppealReceipt(value)
  const v = value as OwnAppeal
  if (!validAppealReason(v.reason)) throw invalid()
  return { ...receipt, reason: v.reason }
}
function root(team: string, author: string) {
  if (!validWindowId(team) || !validWindowId(author))
    throw new ApiError(400, { code: 'INVALID_REQUEST', message: '申诉链接不正确。' })
  return `/me/teams/${team}/received-reviews/${author}`
}
export const appealApi = {
  async window(team: string, author: string) {
    return projectAppealWindow(
      (await http.get<{ data: unknown }>(root(team, author) + '/appeal-window')).data.data,
    )
  },
  async read(team: string, author: string) {
    return projectOwnAppeal(
      (await http.get<{ data: unknown }>(root(team, author) + '/appeal')).data.data,
    )
  },
  async submit(team: string, author: string, body: AppealBody, key: string) {
    if (
      body.policyVersion !== appealPolicy ||
      body.confirmed !== true ||
      !validAppealReason(body.reason) ||
      !/^[A-Za-z0-9_-]{16,100}$/.test(key)
    )
      throw new ApiError(400, {
        code: 'INVALID_REQUEST',
        message: '请核对申诉理由、确认和操作信息。',
      })
    const payload: AppealBody = {
      policyVersion: appealPolicy,
      confirmed: true,
      reason: body.reason,
    }
    return projectAppealReceipt(
      (
        await http.post<{ data: unknown }>(root(team, author) + '/appeal', payload, {
          headers: { 'Idempotency-Key': key },
        })
      ).data.data,
    )
  },
}
