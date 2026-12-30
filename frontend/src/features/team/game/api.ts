import { ApiError, http } from '../../../api/http'
import { teamApi } from '../api'
import { moderationApi } from '../../competition/moderation/api'
import type { DraftContext } from '../drafts/context'
import { isGameRule, updateBody, type GameRule, type GameUpdate } from './model'
export interface GameDraft {
  teamId: string
  teamVersion: number
  reviewStatus: string
  lifecycle: string
  gameRequirement: GameRule
}
export interface GameContext extends DraftContext {
  draft: GameDraft
  sourceError: string
}
const path = (id: string) => `/me/teams/${encodeURIComponent(id)}/game-draft`
const invalid = () =>
  new ApiError(502, {
    code: 'TEAM_SPORT_CONTRACT_INVALID',
    message: '团队游戏要求无法完整核对，请重新读取服务器状态。',
  })
export const teamGameApi = {
  async read(id: string): Promise<GameDraft> {
    const d: GameDraft = (await http.get(path(id))).data.data
    if (
      !d ||
      Object.keys(d).sort().join(',') !==
        'gameRequirement,lifecycle,reviewStatus,teamId,teamVersion' ||
      d.teamId !== id ||
      !Number.isSafeInteger(d.teamVersion) ||
      d.teamVersion < 1 ||
      !['DRAFT', 'PENDING', 'APPROVED'].includes(d.reviewStatus) ||
      !['ACTIVE', 'COMPLETED', 'DISSOLVED'].includes(d.lifecycle) ||
      !isGameRule(d.gameRequirement)
    )
      throw invalid()
    return structuredClone(d)
  },
  async context(id: string): Promise<GameContext> {
    const draft = await teamGameApi.read(id),
      team = await teamApi.detail(id)
    let source: GameContext['source'] = null,
      sourceError = ''
    try {
      source = await moderationApi.publicDetail(team.scopeId)
    } catch {
      sourceError = '当前公开赛事无法读取，请返回团队详情核对来源。'
    }
    return { draft, team, source, sourceError }
  },
  async save(id: string, body: GameUpdate, key: string) {
    if (!/^[A-Za-z0-9_-]{16,100}$/.test(key)) throw new Error('请使用本次明确确认的操作键。')
    const request = updateBody(body.expectedVersion, body.mode, body.gameId)
    const r: { id: string; version: number; lifecycle: string } = (
      await http.put(path(id), request, { headers: { 'Idempotency-Key': key } })
    ).data.data
    if (
      !r ||
      Object.keys(r).sort().join(',') !== 'id,lifecycle,version' ||
      r.id !== id ||
      r.version !== request.expectedVersion + 1 ||
      r.lifecycle !== 'ACTIVE'
    )
      throw invalid()
    return r
  },
}
