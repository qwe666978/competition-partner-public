import { ApiError, http } from '../../../api/http'
import { teamSportApi } from '../sport/api'
import {
  isPositionSportRule,
  updateBody,
  type PositionSportRule,
  type PositionSportUpdate,
} from './model'
import { validId } from '../../user/personal-sport/model'
export interface PositionSportDraft {
  teamId: string
  teamVersion: number
  reviewStatus: string
  lifecycle: string
  positionId: string
  positionCode: string
  title: string
  draftEnabled: boolean
  sportPositionRequirement: PositionSportRule
}
const invalid = () =>
  new ApiError(502, {
    code: 'POSITION_SPORT_CONTRACT_INVALID',
    message: '岗位运动位置响应无法核对，请重新读取；不要重复保存。',
  })
const path = (id: string, code: string) => {
  if (!validId(id) || !/^[A-Za-z0-9_-]{1,40}$/.test(code)) throw invalid()
  return `/me/teams/${id}/positions/${encodeURIComponent(code)}/sport-draft`
}
export const positionSportApi = {
  async read(id: string, code: string): Promise<PositionSportDraft> {
    const d: PositionSportDraft = (await http.get(path(id, code))).data.data
    if (
      !d ||
      Object.keys(d).sort().join(',') !==
        'draftEnabled,lifecycle,positionCode,positionId,reviewStatus,sportPositionRequirement,teamId,teamVersion,title' ||
      d.teamId !== id ||
      d.positionCode !== code ||
      !validId(d.positionId) ||
      !Number.isSafeInteger(d.teamVersion) ||
      d.teamVersion < 1 ||
      typeof d.draftEnabled !== 'boolean' ||
      typeof d.title !== 'string' ||
      !d.title.trim() ||
      !['DRAFT', 'PENDING', 'APPROVED'].includes(d.reviewStatus) ||
      !['ACTIVE', 'COMPLETED', 'DISSOLVED'].includes(d.lifecycle) ||
      !isPositionSportRule(d.sportPositionRequirement)
    )
      throw invalid()
    return structuredClone(d)
  },
  async context(id: string, code: string) {
    const draft = await positionSportApi.read(id, code)
    const base = await teamSportApi.context(id)
    return {
      ...base,
      draft,
      parentVersion: base.draft.teamVersion,
      parentSport: base.draft.sportRequirement.sport,
    }
  },
  async save(id: string, code: string, body: PositionSportUpdate, key: string) {
    if (!/^[A-Za-z0-9_-]{16,100}$/.test(key)) throw invalid()
    const request = updateBody(
      body.expectedVersion,
      body.mode,
      body.hardRequired,
      body.sportPositionIds,
    )
    const r = (await http.put(path(id, code), request, { headers: { 'Idempotency-Key': key } }))
      .data.data
    if (!r || r.id !== id || r.version !== request.expectedVersion + 1 || r.lifecycle !== 'ACTIVE')
      throw invalid()
    return r
  },
}
