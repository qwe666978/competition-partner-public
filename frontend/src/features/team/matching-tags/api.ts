import { ApiError, http } from '../../../api/http'
import { teamApi, type Team } from '../api'
import { matchingProfileApi } from '../../user/matching-profile/api'
import { moderationApi } from '../../competition/moderation/api'
import type { PublicCompetition } from '../../competition/moderation/types'
import type { CodeOption } from '../../user/matching-profile/types'
import {
  goalLabels,
  preferenceLabels,
  isMatchingTags,
  canonicalTags,
  type MatchingTags,
} from './tags'

export interface MatchingDraft {
  teamId: string
  teamVersion: number
  reviewStatus: string
  lifecycle: string
  matching: MatchingTags
}
export interface MatchingUpdate extends MatchingTags {
  expectedVersion: number
}
export interface MatchingContext {
  draft: MatchingDraft
  team: Team
  goals: CodeOption[]
  preferences: CodeOption[]
  source: PublicCompetition | null
  sourceError: string
}
const path = (id: string) => `/me/teams/${encodeURIComponent(id)}/matching-draft`
const invalid = () =>
  new ApiError(502, {
    code: 'MATCHING_CONTRACT_INVALID',
    message: '合作目标与偏好数据无法核对，请重新读取，不要继续保存。',
  })
const version = (value: unknown) =>
  typeof value === 'number' && Number.isSafeInteger(value) && value > 0
function options(value: CodeOption[], known: Record<string, string>) {
  if (
    !Array.isArray(value) ||
    value.length !== Object.keys(known).length ||
    new Set(value.map((item) => item?.code)).size !== value.length ||
    value.some(
      (item) =>
        !item ||
        !Object.hasOwn(known, item.code) ||
        typeof item.label !== 'string' ||
        !item.label.trim() ||
        item.label.length > 100,
    )
  )
    throw invalid()
  return value.map(({ code, label }) => ({ code, label }))
}
export const teamMatchingApi = {
  async read(id: string): Promise<MatchingDraft> {
    const value = (await http.get<{ data: MatchingDraft }>(path(id))).data.data
    if (
      !value ||
      value.teamId !== id ||
      !version(value.teamVersion) ||
      !['DRAFT', 'PENDING', 'APPROVED'].includes(value.reviewStatus) ||
      !['ACTIVE', 'DISSOLVED', 'COMPLETED'].includes(value.lifecycle) ||
      !isMatchingTags(value.matching)
    )
      throw invalid()
    return {
      teamId: value.teamId,
      teamVersion: value.teamVersion,
      reviewStatus: value.reviewStatus,
      lifecycle: value.lifecycle,
      matching: canonicalTags(value.matching),
    }
  },
  async context(id: string): Promise<MatchingContext> {
    const draft = await teamMatchingApi.read(id)
    const [team, catalog] = await Promise.all([teamApi.detail(id), matchingProfileApi.options()])
    const goals = options(catalog.goals, goalLabels),
      preferences = options(catalog.cooperationPreferences, preferenceLabels)
    let source: PublicCompetition | null = null,
      sourceError = ''
    try {
      source = await moderationApi.publicDetail(team.scopeId)
    } catch {
      sourceError = '当前公开赛事无法读取，暂不能保存；可返回团队详情核对来源。'
    }
    return { draft, team, goals, preferences, source, sourceError }
  },
  async save(id: string, body: MatchingUpdate, key: string) {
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
export { consistent, editable } from '../drafts/context'
