import { ApiError, http } from '../../../api/http'
import { teamApi, type Team } from '../api'
import { moderationApi } from '../../competition/moderation/api'
import type { PublicCompetition } from '../../competition/moderation/types'
import { isSchedule, canonicalSchedule, type TeamSchedule, type ScheduleUpdate } from './model'
export interface ScheduleDraft {
  teamId: string
  teamVersion: number
  reviewStatus: string
  lifecycle: string
  schedule: TeamSchedule
}
export interface ScheduleContext {
  draft: ScheduleDraft
  team: Team
  source: PublicCompetition | null
  sourceError: string
}
const path = (id: string) => `/me/teams/${encodeURIComponent(id)}/schedule-draft`
const version = (value: unknown) =>
  typeof value === 'number' && Number.isSafeInteger(value) && value > 0
const invalid = () =>
  new ApiError(502, {
    code: 'SCHEDULE_CONTRACT_INVALID',
    message: '团队时间数据无法核对，请重新读取，不要继续保存。',
  })
export const teamScheduleApi = {
  async read(id: string): Promise<ScheduleDraft> {
    const value = (await http.get<{ data: ScheduleDraft }>(path(id))).data.data
    if (
      !value ||
      value.teamId !== id ||
      !version(value.teamVersion) ||
      !['DRAFT', 'PENDING', 'APPROVED'].includes(value.reviewStatus) ||
      !['ACTIVE', 'COMPLETED', 'DISSOLVED'].includes(value.lifecycle) ||
      !isSchedule(value.schedule)
    )
      throw invalid()
    return {
      teamId: value.teamId,
      teamVersion: value.teamVersion,
      reviewStatus: value.reviewStatus,
      lifecycle: value.lifecycle,
      schedule: canonicalSchedule(value.schedule),
    }
  },
  async context(id: string): Promise<ScheduleContext> {
    const draft = await teamScheduleApi.read(id)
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
  async save(id: string, body: ScheduleUpdate, key: string) {
    const receipt = (
      await http.put<{ data: { id: string; version: number; lifecycle: string } }>(path(id), body, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
    if (
      !receipt ||
      receipt.id !== id ||
      !version(receipt.version) ||
      receipt.version !== body.expectedVersion + 1 ||
      receipt.lifecycle !== 'ACTIVE'
    )
      throw invalid()
    return receipt
  },
}
