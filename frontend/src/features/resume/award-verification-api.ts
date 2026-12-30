import { ApiError, http } from '../../api/http'
import { awardApi } from './award-api'
export const awardVerificationStatement = '本版本该奖项所选材料经平台审核'
export interface AwardVerificationSummary {
  sourceType: 'MATERIAL_REVIEW'
  statement: string
}
export interface AwardVerificationSettings {
  version: number
  contentVersion: number | null
  state: 'DISABLED' | 'STALE' | 'AGE_RESTRICTED' | 'READY' | 'REVIEW_UNAVAILABLE'
  selections: { awardId: string; available: boolean }[]
}
const invalid = () =>
  new ApiError(502, {
    code: 'AWARD_VERIFICATION_CONTRACT_INVALID',
    message: '奖项核验选择无法完整核对，请重新读取。',
  })
const integer = (n: unknown, min = 0): n is number => Number.isSafeInteger(n) && Number(n) >= min
const uuid = (v: unknown): v is string =>
  typeof v === 'string' && /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(v)
export function projectAwardVerification(value: unknown): AwardVerificationSummary | null {
  if (value == null) return null
  const v = value as AwardVerificationSummary
  if (v.sourceType !== 'MATERIAL_REVIEW' || v.statement !== awardVerificationStatement)
    throw invalid()
  return { sourceType: 'MATERIAL_REVIEW', statement: awardVerificationStatement }
}
export function projectAwardVerificationSettings(value: unknown): AwardVerificationSettings {
  const v = value as AwardVerificationSettings
  if (
    !v ||
    !integer(v.version) ||
    !['DISABLED', 'STALE', 'AGE_RESTRICTED', 'READY', 'REVIEW_UNAVAILABLE'].includes(v.state) ||
    !Array.isArray(v.selections) ||
    v.selections.length > 20 ||
    (v.version === 0
      ? v.contentVersion !== null || v.selections.length > 0
      : !integer(v.contentVersion, 1))
  )
    throw invalid()
  if (
    v.selections.some((s) => !s || !uuid(s.awardId) || typeof s.available !== 'boolean') ||
    new Set(v.selections.map((s) => s.awardId)).size !== v.selections.length
  )
    throw invalid()
  if (
    (v.state === 'DISABLED') !== (v.selections.length === 0) ||
    (v.state === 'READY' && !v.selections.every((s) => s.available)) ||
    (v.state === 'REVIEW_UNAVAILABLE' && v.selections.every((s) => s.available)) ||
    (['STALE', 'AGE_RESTRICTED'].includes(v.state) && v.selections.some((s) => s.available))
  )
    throw invalid()
  return {
    version: v.version,
    contentVersion: v.contentVersion,
    state: v.state,
    selections: v.selections.map((s) => ({ awardId: s.awardId, available: s.available })),
  }
}
export const awardVerificationApi = {
  async read(id: string) {
    return projectAwardVerificationSettings(
      (
        await http.get<{ data: unknown }>(
          `/me/experiences/${encodeURIComponent(id)}/award-verification-settings`,
        )
      ).data.data,
    )
  },
  async context(id: string) {
    const awards = await awardApi.context(id),
      settings = await awardVerificationApi.read(id)
    if (settings.state === 'READY' && settings.contentVersion !== awards.version)
      throw new ApiError(409, {
        code: 'AWARD_CONTEXT_CHANGED',
        message: '奖项版本已变化，请重新读取。',
      })
    return { awards, settings }
  },
  async save(
    id: string,
    input: {
      expectedVersion: number
      expectedContentVersion: number
      awardIds: string[]
      policyVersion: 'AWARD_VERIFICATION_V1'
      consentAccepted: boolean
    },
    key: string,
  ) {
    const r = (
      await http.post<{
        data: { version: number; contentVersion: number; selectedCount: number; recordedAt: string }
      }>(`/me/experiences/${encodeURIComponent(id)}/award-verification-settings`, input, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
    if (
      !r ||
      r.version !== input.expectedVersion + 1 ||
      r.contentVersion !== input.expectedContentVersion ||
      r.selectedCount !== input.awardIds.length ||
      typeof r.recordedAt !== 'string' ||
      !/Z$/.test(r.recordedAt) ||
      !Number.isFinite(Date.parse(r.recordedAt))
    )
      throw invalid()
    return { version: r.version, contentVersion: r.contentVersion, selectedCount: r.selectedCount }
  },
}
