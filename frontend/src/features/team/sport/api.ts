import { ApiError, http } from '../../../api/http'
import { teamApi } from '../api'
import { moderationApi } from '../../competition/moderation/api'
import type { DraftContext } from '../drafts/context'
import { isSportRule, updateBody, type SportRule, type SportUpdate } from './model'
export interface SportDraft {
  teamId: string
  teamVersion: number
  reviewStatus: string
  lifecycle: string
  sportRequirement: SportRule
}
export interface SportContext extends DraftContext {
  draft: SportDraft
  sourceError: string
}
const path = (id: string) => `/me/teams/${encodeURIComponent(id)}/sport-draft`
const invalid = () =>
  new ApiError(502, {
    code: 'TEAM_SPORT_CONTRACT_INVALID',
    message: '团队运动项目无法完整核对，请重新读取服务器状态。',
  })
export const teamSportApi = {
  async read(id: string): Promise<SportDraft> {
    const d: SportDraft = (await http.get(path(id))).data.data
    if (
      !d ||
      Object.keys(d).sort().join(',') !==
        'lifecycle,reviewStatus,sportRequirement,teamId,teamVersion' ||
      d.teamId !== id ||
      !Number.isSafeInteger(d.teamVersion) ||
      d.teamVersion < 1 ||
      !['DRAFT', 'PENDING', 'APPROVED'].includes(d.reviewStatus) ||
      !['ACTIVE', 'COMPLETED', 'DISSOLVED'].includes(d.lifecycle) ||
      !isSportRule(d.sportRequirement)
    )
      throw invalid()
    return structuredClone(d)
  },
  async context(id: string): Promise<SportContext> {
    const draft = await teamSportApi.read(id),
      team = await teamApi.detail(id)
    let source: SportContext['source'] = null,
      sourceError = ''
    try {
      source = await moderationApi.publicDetail(team.scopeId)
    } catch {
      sourceError = '当前公开赛事无法读取，请返回团队详情核对来源。'
    }
    return { draft, team, source, sourceError }
  },
  async save(id: string, body: SportUpdate, key: string) {
    if (!/^[A-Za-z0-9_-]{16,100}$/.test(key)) throw new Error('请使用本次明确确认的操作键。')
    const request = updateBody(body.expectedVersion, body.mode, body.sportId)
    const r: { id: string; version: number; lifecycle: string } = (
      await http.put(path(id), request, { headers: { 'Idempotency-Key': key } })
    ).data.data
    if (!r || r.id !== id || r.version !== request.expectedVersion + 1 || r.lifecycle !== 'ACTIVE')
      throw invalid()
    return r
  },
}
