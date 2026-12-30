import { ApiError, http } from '../../../api/http'
import { teamApi, type Team } from '../api'
import { moderationApi } from '../../competition/moderation/api'
import type { PublicCompetition } from '../../competition/moderation/types'
import { isRequirement, type PositionTimeItem, type PositionTimeUpdate } from './model'
export interface PositionTimeDraft {
  teamId: string
  teamVersion: number
  reviewStatus: string
  lifecycle: string
  positions: PositionTimeItem[]
}
export interface PositionTimeContext {
  draft: PositionTimeDraft
  team: Team
  source: PublicCompetition | null
  sourceError: string
}
const path = (id: string) => `/me/teams/${encodeURIComponent(id)}/position-time-draft`
const version = (v: unknown) => typeof v === 'number' && Number.isSafeInteger(v) && v > 0
const invalid = () =>
  new ApiError(502, {
    code: 'POSITION_TIME_CONTRACT_INVALID',
    message: '岗位时间要求无法完整核对，请重新读取，不要继续保存。',
  })
export const positionTimeApi = {
  async read(id: string): Promise<PositionTimeDraft> {
    const v = (await http.get<{ data: PositionTimeDraft }>(path(id))).data.data
    if (
      !v ||
      v.teamId !== id ||
      !version(v.teamVersion) ||
      !['DRAFT', 'PENDING', 'APPROVED'].includes(v.reviewStatus) ||
      !['ACTIVE', 'COMPLETED', 'DISSOLVED'].includes(v.lifecycle) ||
      !Array.isArray(v.positions) ||
      v.positions.length > 20 ||
      v.positions.some(
        (p) =>
          !p ||
          typeof p.positionId !== 'string' ||
          !/^[1-9][0-9]{0,18}$/.test(p.positionId) ||
          typeof p.positionCode !== 'string' ||
          !/^[A-Za-z0-9_-]{1,40}$/.test(p.positionCode) ||
          typeof p.title !== 'string' ||
          !p.title.trim() ||
          !isRequirement(p.timeRequirement),
      ) ||
      new Set(v.positions.map((p) => p.positionCode)).size !== v.positions.length ||
      new Set(v.positions.map((p) => p.positionId)).size !== v.positions.length
    )
      throw invalid()
    return {
      teamId: v.teamId,
      teamVersion: v.teamVersion,
      reviewStatus: v.reviewStatus,
      lifecycle: v.lifecycle,
      positions: v.positions.map((p) => ({
        positionId: p.positionId,
        positionCode: p.positionCode,
        title: p.title,
        timeRequirement: {
          syncMode: p.timeRequirement.syncMode,
          weeklyHours: p.timeRequirement.weeklyHours,
          hardMinimum: p.timeRequirement.hardMinimum,
        },
      })),
    }
  },
  async context(id: string): Promise<PositionTimeContext> {
    const draft = await positionTimeApi.read(id)
    const team = await teamApi.detail(id)
    let source: PublicCompetition | null = null,
      sourceError = ''
    try {
      source = await moderationApi.publicDetail(team.scopeId)
    } catch {
      sourceError = '当前公开赛事无法读取，暂不能保存；可返回团队详情核对来源。'
    }
    return { draft, team, source, sourceError }
  },
  async save(id: string, body: PositionTimeUpdate, key: string) {
    const r = (
      await http.put<{ data: { id: string; version: number; lifecycle: string } }>(path(id), body, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
    if (
      !r ||
      r.id !== id ||
      !version(r.version) ||
      r.version !== body.expectedVersion + 1 ||
      r.lifecycle !== 'ACTIVE'
    )
      throw invalid()
    return r
  },
}
