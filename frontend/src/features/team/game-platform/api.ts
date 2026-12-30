import { teamGameApi, type GameDraft } from '../game/api'
import { platformSettingsApi } from '../../user/game-platforms/api'
import { ApiError, http } from '../../../api/http'
import { teamApi } from '../api'
import { moderationApi } from '../../competition/moderation/api'
import type { DraftContext } from '../drafts/context'
import { isPlatformRule, updateBody, type PlatformRule, type PlatformUpdate } from './editorModel'
export interface PlatformDraft {
  teamId: string
  teamVersion: number
  reviewStatus: string
  lifecycle: string
  gamePlatformRequirement: PlatformRule
}
export interface PlatformContext extends DraftContext {
  draft: PlatformDraft
  parent: GameDraft
  sourceError: string
}
const path = (id: string) => `/me/teams/${encodeURIComponent(id)}/game-platform-draft`
const invalid = () =>
  new ApiError(502, {
    code: 'TEAM_PLATFORM_CONTRACT_INVALID',
    message: '团队平台要求无法完整核对，请重新读取服务器状态。',
  })
export const teamPlatformApi = {
  catalog: platformSettingsApi.catalog,
  async read(id: string): Promise<PlatformDraft> {
    const d: PlatformDraft = (await http.get(path(id))).data.data
    if (
      !d ||
      Object.keys(d).sort().join(',') !==
        'gamePlatformRequirement,lifecycle,reviewStatus,teamId,teamVersion' ||
      d.teamId !== id ||
      !Number.isSafeInteger(d.teamVersion) ||
      d.teamVersion < 1 ||
      !['DRAFT', 'PENDING', 'APPROVED'].includes(d.reviewStatus) ||
      !['ACTIVE', 'COMPLETED', 'DISSOLVED'].includes(d.lifecycle) ||
      !isPlatformRule(d.gamePlatformRequirement)
    )
      throw invalid()
    return structuredClone(d)
  },
  async context(id: string): Promise<PlatformContext> {
    const draft = await teamPlatformApi.read(id),
      team = await teamApi.detail(id),
      parent = await teamGameApi.read(id)
    let source: PlatformContext['source'] = null,
      sourceError = ''
    try {
      source = await moderationApi.publicDetail(team.scopeId)
    } catch {
      sourceError = '当前公开赛事无法读取，请返回团队详情核对来源。'
    }
    const chosen = draft.gamePlatformRequirement.platform
    if (chosen && chosen.gameId !== parent.gameRequirement.game?.id) throw invalid()
    return { draft, team, parent, source, sourceError }
  },
  async save(id: string, body: PlatformUpdate, key: string) {
    if (!/^[A-Za-z0-9_-]{16,100}$/.test(key)) throw new Error('请使用本次明确确认的操作键。')
    const request = updateBody(body.expectedVersion, body.mode, body.platformId)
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
