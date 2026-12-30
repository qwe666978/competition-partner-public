import { ApiError, http } from '../../api/http'
import { projectScores, type Scores } from './private-api'
import { validWindowId } from './window-api'
export const sharingPolicy = 'RECIPIENT_SCORES_V1' as const
export const receivedNotice = '经作者单独授权展示五维；站内合作评价不代表官方参赛或获奖证明。'
export interface SharingSettings {
  policyVersion: typeof sharingPolicy
  allowScores: boolean
  version: number
}
export interface SharingBody {
  policyVersion: typeof sharingPolicy
  expectedVersion: number
  allowScores: boolean
  confirmed: true
}
export interface ReceivedScores {
  scores: Scores
  notice: typeof receivedNotice
}
const invalid = () =>
  new ApiError(502, {
    code: 'SCORE_SHARING_CONTRACT_INVALID',
    message: '评价展示响应无法完整核对，请重新读取。',
  })
export function projectSettings(value: unknown): SharingSettings {
  const r = value as SharingSettings | null
  if (
    !r ||
    r.policyVersion !== sharingPolicy ||
    typeof r.allowScores !== 'boolean' ||
    !Number.isSafeInteger(r.version) ||
    r.version < 0 ||
    (r.version === 0 && r.allowScores)
  )
    throw invalid()
  return { policyVersion: sharingPolicy, allowScores: r.allowScores, version: r.version }
}
export function projectReceived(value: unknown): ReceivedScores {
  const r = value as ReceivedScores | null
  if (!r || r.notice !== receivedNotice) throw invalid()
  return { scores: projectScores(r.scores), notice: receivedNotice }
}
function root(team: string, target: string) {
  if (!validWindowId(team) || !validWindowId(target))
    throw new ApiError(400, { code: 'INVALID_REQUEST', message: '评价展示链接不正确。' })
  return `/me/teams/${team}`
}
export const sharingApi = {
  async settings(team: string, target: string) {
    return projectSettings(
      (await http.get<{ data: unknown }>(`${root(team, target)}/reviews/${target}/score-sharing`))
        .data.data,
    )
  },
  async save(team: string, target: string, body: SharingBody, key: string) {
    if (
      body.policyVersion !== sharingPolicy ||
      !Number.isSafeInteger(body.expectedVersion) ||
      body.expectedVersion < 0 ||
      body.expectedVersion >= Number.MAX_SAFE_INTEGER ||
      typeof body.allowScores !== 'boolean' ||
      body.confirmed !== true
    )
      throw new ApiError(400, {
        code: 'INVALID_REQUEST',
        message: '请核对展示政策、版本、选择及确认。',
      })
    const payload: SharingBody = {
      policyVersion: sharingPolicy,
      expectedVersion: body.expectedVersion,
      allowScores: body.allowScores,
      confirmed: true,
    }
    const result = projectSettings(
      (
        await http.post<{ data: unknown }>(
          `${root(team, target)}/reviews/${target}/score-sharing`,
          payload,
          { headers: { 'Idempotency-Key': key } },
        )
      ).data.data,
    )
    if (
      result.version !== payload.expectedVersion + 1 ||
      result.allowScores !== payload.allowScores
    )
      throw invalid()
    return result
  },
  async received(team: string, author: string) {
    return projectReceived(
      (await http.get<{ data: unknown }>(`${root(team, author)}/received-reviews/${author}`)).data
        .data,
    )
  },
}
