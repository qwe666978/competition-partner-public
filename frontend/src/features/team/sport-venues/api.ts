import { ApiError, http } from '../../../api/http'
import { teamApi } from '../api'
import { moderationApi } from '../../competition/moderation/api'
import type { DraftContext } from '../drafts/context'
import { validId } from '../../user/personal-sport/model'
import { isVenueRule, updateBody, type Rule, type Update } from './model'
export interface Draft {
  teamId: string
  teamVersion: number
  reviewStatus: string
  lifecycle: string
  sportVenueRequirement: Rule
}
export interface Context extends DraftContext {
  draft: Draft
  sourceError: string
}
const path = (id: string) => {
  if (!validId(id)) throw new Error('团队编号无效。')
  return `/me/teams/${id}/sport-venue-draft`
}
const invalid = () =>
  new ApiError(502, {
    code: 'TEAM_SPORT_VENUE_CONTRACT_INVALID',
    message: '团队场地响应无法完整核对，请重新读取服务器状态。',
  })
export const teamVenueApi = {
  async read(id: string): Promise<Draft> {
    const d: Draft = (await http.get(path(id))).data.data
    if (
      !d ||
      Object.keys(d).sort().join(',') !==
        'lifecycle,reviewStatus,sportVenueRequirement,teamId,teamVersion' ||
      d.teamId !== id ||
      !Number.isSafeInteger(d.teamVersion) ||
      d.teamVersion < 1 ||
      !['DRAFT', 'PENDING', 'APPROVED'].includes(d.reviewStatus) ||
      !['ACTIVE', 'COMPLETED', 'DISSOLVED'].includes(d.lifecycle) ||
      !isVenueRule(d.sportVenueRequirement)
    )
      throw invalid()
    return structuredClone(d)
  },
  async context(id: string): Promise<Context> {
    const draft = await teamVenueApi.read(id),
      team = await teamApi.detail(id)
    let source: Context['source'] = null,
      sourceError = ''
    try {
      source = await moderationApi.publicDetail(team.scopeId)
    } catch {
      sourceError = '当前公开赛事无法读取，请返回团队详情核对来源。'
    }
    return { draft, team, source, sourceError }
  },
  async save(id: string, input: Update, key: string) {
    if (!/^[A-Za-z0-9_-]{16,100}$/.test(key)) throw new Error('请使用本次明确确认的操作键。')
    const body = updateBody(input.expectedVersion, input)
    const r: { id: string; version: number; lifecycle: string } = (
      await http.put(path(id), body, { headers: { 'Idempotency-Key': key } })
    ).data.data
    if (
      !r ||
      Object.keys(r).sort().join(',') !== 'id,lifecycle,version' ||
      r.id !== id ||
      r.version !== body.expectedVersion + 1 ||
      r.lifecycle !== 'ACTIVE'
    )
      throw invalid()
    return r
  },
}
