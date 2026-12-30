import type { GameDraft } from '../game/api'
import { teamPlatformApi, type PlatformDraft } from '../game-platform/api'
import type { PlatformItem } from '../game-platform/editorModel'
import { regionSettingsApi } from '../../user/game-regions/api'
import { ApiError, http } from '../../../api/http'
import type { DraftContext } from '../drafts/context'
import { isRegionRule, updateBody, type RegionRule, type RegionUpdate } from './editorModel'
export interface RegionDraft {
  teamId: string
  teamVersion: number
  reviewStatus: string
  lifecycle: string
  gameRegionRequirement: RegionRule
}
export interface RegionContext extends DraftContext {
  draft: RegionDraft
  parent: PlatformDraft
  gameParent: GameDraft
  sourceError: string
}
const path = (id: string) => `/me/teams/${encodeURIComponent(id)}/game-region-draft`
const invalid = () =>
  new ApiError(502, {
    code: 'TEAM_REGION_CONTRACT_INVALID',
    message: '团队区服要求无法完整核对，请重新读取服务器状态。',
  })
export const teamRegionApi = {
  async catalog(parent: PlatformItem, page: number, keyword: string) {
    const result = await regionSettingsApi.catalog(parent, page, keyword)
    if (
      result.items.some(
        (item) =>
          !isRegionRule({
            mode: 'SELECTED',
            region: { ...item, platformId: parent.id, enabled: true },
          }),
      )
    )
      throw invalid()
    return result
  },
  async read(id: string): Promise<RegionDraft> {
    const d: RegionDraft = (await http.get(path(id))).data.data
    if (
      !d ||
      Object.keys(d).sort().join(',') !==
        'gameRegionRequirement,lifecycle,reviewStatus,teamId,teamVersion' ||
      d.teamId !== id ||
      !Number.isSafeInteger(d.teamVersion) ||
      d.teamVersion < 1 ||
      !['DRAFT', 'PENDING', 'APPROVED'].includes(d.reviewStatus) ||
      !['ACTIVE', 'COMPLETED', 'DISSOLVED'].includes(d.lifecycle) ||
      !isRegionRule(d.gameRegionRequirement)
    )
      throw invalid()
    return structuredClone(d)
  },
  async context(id: string): Promise<RegionContext> {
    const draft = await teamRegionApi.read(id),
      parentContext = await teamPlatformApi.context(id)
    const chosen = draft.gameRegionRequirement.region
    if (chosen && chosen.platformId !== parentContext.draft.gamePlatformRequirement.platform?.id)
      throw invalid()
    return {
      draft,
      parent: parentContext.draft,
      gameParent: parentContext.parent,
      team: parentContext.team,
      source: parentContext.source,
      sourceError: parentContext.sourceError,
    }
  },
  async save(id: string, body: RegionUpdate, key: string) {
    if (!/^[A-Za-z0-9_-]{16,100}$/.test(key)) throw new Error('请使用本次明确确认的操作键。')
    const request = updateBody(body.expectedVersion, body.mode, body.regionId)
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
