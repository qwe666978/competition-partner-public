import { ApiError, http } from '../../../api/http'
import { teamSportApi } from '../sport/api'
import { isRule, isScale, updateBody, type Rule, type Update, type Scale } from './model'
import { validId } from '../../user/personal-sport/model'
export interface Draft {
  teamId: string
  teamVersion: number
  reviewStatus: string
  lifecycle: string
  positionId: string
  positionCode: string
  title: string
  draftEnabled: boolean
  sportLevelRequirement: Rule
}
export interface Available {
  teamId: string
  teamVersion: number
  positionId: string
  positionCode: string
  sportId: string
  scale: Scale | null
}
const invalid = () =>
  new ApiError(502, {
    code: 'POSITION_SPORT_LEVEL_CONTRACT_INVALID',
    message: '岗位水平响应无法核对，请重新读取；不要重复保存。',
  })
const exact = (v: object, keys: string) => Object.keys(v).sort().join(',') === keys
const path = (id: string, code: string) => {
  if (!validId(id) || !/^[A-Za-z0-9_-]{1,40}$/.test(code)) throw invalid()
  return `/me/teams/${id}/positions/${encodeURIComponent(code)}/sport-level-draft`
}
export const positionLevelApi = {
  async read(id: string, code: string): Promise<Draft> {
    const d: Draft = (await http.get(path(id, code))).data.data
    if (
      !d ||
      !exact(
        d,
        'draftEnabled,lifecycle,positionCode,positionId,reviewStatus,sportLevelRequirement,teamId,teamVersion,title',
      ) ||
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
      !isRule(d.sportLevelRequirement)
    )
      throw invalid()
    return structuredClone(d)
  },
  async context(id: string, code: string) {
    const draft = await positionLevelApi.read(id, code),
      base = await teamSportApi.context(id)
    return {
      ...base,
      draft,
      parentVersion: base.draft.teamVersion,
      parentSport: base.draft.sportRequirement.sport,
    }
  },
  async available(id: string, code: string): Promise<Available> {
    const d: Available = (await http.get(`${path(id, code)}/available-scale`)).data.data
    if (
      !d ||
      !exact(d, 'positionCode,positionId,scale,sportId,teamId,teamVersion') ||
      d.teamId !== id ||
      d.positionCode !== code ||
      !validId(d.positionId) ||
      !validId(d.sportId) ||
      !Number.isSafeInteger(d.teamVersion) ||
      d.teamVersion < 1 ||
      (d.scale !== null && !isScale(d.scale))
    )
      throw invalid()
    return structuredClone(d)
  },
  async save(id: string, code: string, body: Update, key: string) {
    if (!/^[A-Za-z0-9_-]{16,100}$/.test(key)) throw invalid()
    const request = updateBody(body.expectedVersion, body.mode, body.hardRequired, body)
    const r = (await http.put(path(id, code), request, { headers: { 'Idempotency-Key': key } }))
      .data.data
    if (
      !r ||
      !exact(r, 'id,lifecycle,version') ||
      r.id !== id ||
      r.version !== request.expectedVersion + 1 ||
      r.lifecycle !== 'ACTIVE'
    )
      throw invalid()
    return r
  },
}
