import { ApiError, http } from '../../api/http'
import { experienceApi } from './api'
import { dateValid, domains } from './model'

export const publicationFields = {
  ROLE: '角色',
  RESULT: '成果',
  START_DATE: '开始日期',
  END_DATE: '结束日期',
  AWARDS: '奖项',
} as const
export type PublicationField = keyof typeof publicationFields
export type PublicationState = 'DISABLED' | 'STALE' | 'AGE_RESTRICTED' | 'PREPARED'
export interface PublicationSettings {
  version: number
  contentVersion: number | null
  enabled: boolean
  fields: PublicationField[]
  state: PublicationState
  publicAvailable: false
}
export interface PublicationContent {
  title: string
  categoryCode: string
  sourceType: 'USER_CLAIM'
  roleText: string | null
  resultText: string | null
  startDate: string | null
  endDate: string | null
  awards: { name: string; levelText: string; awardedOn: string | null; sourceType: 'USER_CLAIM' }[]
}
export interface PublicationContext {
  title: string
  currentVersion: number
  settings: PublicationSettings
  content: PublicationContent | null
}
export interface PublicationInput {
  expectedVersion: number
  expectedContentVersion: number
  enabled: boolean
  fields: PublicationField[]
  policyVersion: 'RESUME_PUBLICATION_V1'
  consentAccepted: boolean
}
const invalid = () =>
  new ApiError(502, {
    code: 'PUBLICATION_CONTRACT_INVALID',
    message: '设置、版本或预览无法完整核对，请重新读取。',
  })
const integer = (v: unknown, min = 1): v is number => Number.isSafeInteger(v) && Number(v) >= min
const text = (v: unknown, max: number, required = false): v is string =>
  typeof v === 'string' && [...v].length <= max && (!required || v.trim().length > 0)
const base = (id: string) => `/me/experiences/${encodeURIComponent(id)}/publication-settings`

function projectSettings(value: unknown, currentVersion: number): PublicationSettings {
  const s = value as PublicationSettings | null
  if (
    !s ||
    !integer(s.version, 0) ||
    typeof s.enabled !== 'boolean' ||
    s.publicAvailable !== false ||
    !Array.isArray(s.fields) ||
    s.fields.length > 5 ||
    new Set(s.fields).size !== s.fields.length ||
    s.fields.some((f) => typeof f !== 'string' || !Object.hasOwn(publicationFields, f)) ||
    (s.version === 0
      ? s.contentVersion !== null || s.enabled || s.fields.length !== 0
      : !integer(s.contentVersion) || s.contentVersion > currentVersion)
  )
    throw invalid()
  const state = !s.enabled
    ? 'DISABLED'
    : s.contentVersion !== currentVersion
      ? 'STALE'
      : s.state === 'AGE_RESTRICTED'
        ? 'AGE_RESTRICTED'
        : 'PREPARED'
  if (s.state !== state) throw invalid()
  return {
    version: s.version,
    contentVersion: s.contentVersion,
    enabled: s.enabled,
    fields: (Object.keys(publicationFields) as PublicationField[]).filter((f) =>
      s.fields.includes(f),
    ),
    state,
    publicAvailable: false,
  }
}

export function projectContent(value: unknown, s: PublicationSettings): PublicationContent | null {
  if (s.state !== 'PREPARED') {
    if (value !== null) throw invalid()
    return null
  }
  const c = value as PublicationContent | null
  if (
    !c ||
    !text(c.title, 100, true) ||
    !Object.hasOwn(domains, c.categoryCode) ||
    c.sourceType !== 'USER_CLAIM' ||
    !Array.isArray(c.awards) ||
    c.awards.length > 100
  )
    throw invalid()
  for (const [field, key, max] of [
    ['ROLE', 'roleText', 200],
    ['RESULT', 'resultText', 2000],
  ] as const) {
    if (s.fields.includes(field) ? !text(c[key], max) : c[key] !== null) throw invalid()
  }
  for (const [field, key] of [
    ['START_DATE', 'startDate'],
    ['END_DATE', 'endDate'],
  ] as const) {
    if (s.fields.includes(field) ? !dateValid(c[key]) : c[key] !== null) throw invalid()
  }
  if (!s.fields.includes('AWARDS') && c.awards.length) throw invalid()
  if (c.startDate && c.endDate && c.startDate > c.endDate) throw invalid()
  const awards = c.awards.map((a) => {
    if (
      !a ||
      !text(a.name, 100, true) ||
      !text(a.levelText, 100) ||
      !dateValid(a.awardedOn) ||
      a.sourceType !== 'USER_CLAIM'
    )
      throw invalid()
    return {
      name: a.name,
      levelText: a.levelText,
      awardedOn: a.awardedOn,
      sourceType: 'USER_CLAIM' as const,
    }
  })
  return {
    title: c.title,
    categoryCode: c.categoryCode,
    sourceType: 'USER_CLAIM',
    roleText: c.roleText,
    resultText: c.resultText,
    startDate: c.startDate,
    endDate: c.endDate,
    awards,
  }
}

export const publicationApi = {
  async context(id: string): Promise<PublicationContext> {
    const experience = await experienceApi.detail(id)
    const value = (
      await http.get<{ data: { settings: unknown; content: unknown } }>(base(id) + '/preview')
    ).data.data
    if (!value) throw invalid()
    const settings = projectSettings(value.settings, experience.version)
    const content = projectContent(value.content, settings)
    if (
      content &&
      (content.title !== experience.title || content.categoryCode !== experience.categoryCode)
    )
      throw invalid()
    return { title: experience.title, currentVersion: experience.version, settings, content }
  },
  async save(id: string, input: PublicationInput, key: string) {
    const r = (
      await http.post<{
        data: { version: number; contentVersion: number; enabled: boolean; recordedAt: string }
      }>(base(id), input, { headers: { 'Idempotency-Key': key } })
    ).data.data
    if (
      !r ||
      !integer(r.version) ||
      r.version !== input.expectedVersion + 1 ||
      r.contentVersion !== input.expectedContentVersion ||
      r.enabled !== input.enabled ||
      typeof r.recordedAt !== 'string' ||
      !/Z$/.test(r.recordedAt) ||
      !Number.isFinite(Date.parse(r.recordedAt))
    )
      throw invalid()
    return {
      version: r.version,
      contentVersion: r.contentVersion,
      enabled: r.enabled,
      recordedAt: r.recordedAt,
    }
  },
}
