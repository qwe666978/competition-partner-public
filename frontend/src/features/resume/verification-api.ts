import { ApiError, http } from '../../api/http'
export const verificationStatement = '本版本所选材料经平台审核'
export interface VerificationSummary {
  sourceType: 'MATERIAL_REVIEW'
  statement: string
}
export interface VerificationSettings {
  version: number
  contentVersion: number | null
  enabled: boolean
  state: 'DISABLED' | 'STALE' | 'AGE_RESTRICTED' | 'REVIEW_UNAVAILABLE' | 'READY'
  verification: VerificationSummary | null
}
const invalid = () =>
  new ApiError(502, {
    code: 'VERIFICATION_CONTRACT_INVALID',
    message: '核验摘要设置无法完整核对，请重新读取。',
  })
const integer = (n: unknown, min = 0): n is number => Number.isSafeInteger(n) && Number(n) >= min
export function projectVerification(value: unknown): VerificationSummary | null {
  if (value == null) return null
  const v = value as VerificationSummary
  if (v.sourceType !== 'MATERIAL_REVIEW' || v.statement !== verificationStatement) throw invalid()
  return { sourceType: 'MATERIAL_REVIEW', statement: verificationStatement }
}
export function projectVerificationSettings(value: unknown): VerificationSettings {
  const v = value as VerificationSettings
  if (
    !v ||
    !integer(v.version) ||
    typeof v.enabled !== 'boolean' ||
    !['DISABLED', 'STALE', 'AGE_RESTRICTED', 'REVIEW_UNAVAILABLE', 'READY'].includes(v.state) ||
    (v.version === 0 ? v.contentVersion !== null || v.enabled : !integer(v.contentVersion, 1)) ||
    (v.enabled ? v.state === 'DISABLED' : v.state !== 'DISABLED')
  )
    throw invalid()
  const verification = projectVerification(v.verification)
  if ((v.state === 'READY') !== (verification !== null)) throw invalid()
  return {
    version: v.version,
    contentVersion: v.contentVersion,
    enabled: v.enabled,
    state: v.state,
    verification,
  }
}
export const verificationApi = {
  async read(id: string) {
    return projectVerificationSettings(
      (
        await http.get<{ data: unknown }>(
          `/me/experiences/${encodeURIComponent(id)}/verification-settings`,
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
      policyVersion: 'RESUME_VERIFICATION_V1'
      consentAccepted: boolean
    },
    key: string,
  ) {
    const r = (
      await http.post<{
        data: { version: number; contentVersion: number; enabled: boolean; recordedAt: string }
      }>(`/me/experiences/${encodeURIComponent(id)}/verification-settings`, input, {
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
