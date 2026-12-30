import { ApiError, http } from '../../api/http'
export interface SourceSummary {
  sourceType: 'SITE_MEMBERSHIP' | 'USER_CLAIM'
  competitionTitle: string
}
export interface SourceSettings {
  version: number
  contentVersion: number | null
  enabled: boolean
  state: 'DISABLED' | 'STALE' | 'AGE_RESTRICTED' | 'SOURCE_UNAVAILABLE' | 'READY'
  source: SourceSummary | null
}
const invalid = () =>
  new ApiError(502, {
    code: 'SOURCE_CONTRACT_INVALID',
    message: '来源设置无法完整核对，请重新读取。',
  })
const integer = (n: unknown, min = 0): n is number => Number.isSafeInteger(n) && Number(n) >= min
export function projectSource(value: unknown): SourceSummary | null {
  if (value == null) return null
  const s = value as SourceSummary
  if (
    !['SITE_MEMBERSHIP', 'USER_CLAIM'].includes(s.sourceType) ||
    typeof s.competitionTitle !== 'string' ||
    !s.competitionTitle.trim()
  )
    throw invalid()
  return { sourceType: s.sourceType, competitionTitle: s.competitionTitle }
}
export function projectSourceSettings(value: unknown): SourceSettings {
  const s = value as SourceSettings
  if (
    !s ||
    !integer(s.version) ||
    typeof s.enabled !== 'boolean' ||
    !['DISABLED', 'STALE', 'AGE_RESTRICTED', 'SOURCE_UNAVAILABLE', 'READY'].includes(s.state) ||
    (s.version === 0 ? s.contentVersion !== null || s.enabled : !integer(s.contentVersion, 1)) ||
    (s.enabled ? s.state === 'DISABLED' : s.state !== 'DISABLED')
  )
    throw invalid()
  const source = projectSource(s.source)
  if ((s.state === 'READY') !== (source !== null)) throw invalid()
  return {
    version: s.version,
    contentVersion: s.contentVersion,
    enabled: s.enabled,
    state: s.state,
    source,
  }
}
export const sourceApi = {
  async read(id: string) {
    return projectSourceSettings(
      (
        await http.get<{ data: unknown }>(
          `/me/experiences/${encodeURIComponent(id)}/source-settings`,
        )
      ).data.data,
    )
  },
  async save(
    id: string,
    input: {
      expectedVersion: number
      expectedContentVersion: number
      enabled: boolean
      policyVersion: 'RESUME_SOURCE_V1'
      consentAccepted: boolean
    },
    key: string,
  ) {
    const r = (
      await http.post<{
        data: { version: number; contentVersion: number; enabled: boolean; recordedAt: string }
      }>(`/me/experiences/${encodeURIComponent(id)}/source-settings`, input, {
        headers: { 'Idempotency-Key': key },
      })
    ).data.data
    if (
      !r ||
      r.version !== input.expectedVersion + 1 ||
      r.contentVersion !== input.expectedContentVersion ||
      r.enabled !== input.enabled ||
      typeof r.recordedAt !== 'string' ||
      !/Z$/.test(r.recordedAt) ||
      !Number.isFinite(Date.parse(r.recordedAt))
    )
      throw invalid()
    return { version: r.version, contentVersion: r.contentVersion, enabled: r.enabled }
  },
}
