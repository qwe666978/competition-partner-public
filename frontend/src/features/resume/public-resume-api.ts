import { parseSummary } from '../review/summary'
import { ApiError, http } from '../../api/http'
import { sourceApi, projectSource, type SourceSettings } from './source-api'
import { verificationApi, projectVerification, type VerificationSettings } from './verification-api'
import {
  awardVerificationApi,
  projectAwardVerification,
  type AwardVerificationSettings,
  type AwardVerificationSummary,
} from './award-verification-api'
import {
  publicationApi,
  projectContent,
  type PublicationContext,
  type PublicationField,
  type PublicationContent,
} from './publication-api'

export interface PublicProfile {
  publicId: string | null
  publicName: string
  version: number
  generation: number
  enabled: boolean
  state: 'DISABLED' | 'ENABLED' | 'RECONFIRM_REQUIRED'
  available: boolean
}
export interface PublicEntry {
  awardVerificationSettingsVersion?: number
  verificationSettingsVersion?: number
  sourceSettingsVersion?: number
  version: number
  contentVersion: number | null
  settingsVersion: number | null
  enabled: boolean
  state:
    | 'NOT_PUBLISHED'
    | 'WITHDRAWN'
    | 'PAGE_DISABLED'
    | 'RECONFIRM_REQUIRED'
    | 'CONTENT_CHANGED'
    | 'SETTINGS_CHANGED'
    | 'PUBLISHED'
  publicAvailable: boolean
}
export interface PublicProfileInput {
  expectedVersion: number
  publicName: string
  enabled: boolean
  policyVersion: 'PUBLIC_RESUME_V1'
  consentAccepted: boolean
}
export interface PublicEntryInput {
  expectedAwardVerificationSettingsVersion?: number
  expectedVerificationSettingsVersion?: number
  expectedSourceSettingsVersion?: number
  expectedVersion: number
  expectedProfileVersion: number
  expectedContentVersion: number
  expectedSettingsVersion: number
  policyVersion: 'PUBLIC_RESUME_V1'
  consentAccepted: true
}
export interface PublishContext {
  awardVerification?: AwardVerificationSettings
  verification?: VerificationSettings
  source?: SourceSettings
  preview: PublicationContext
  profile: PublicProfile
  entry: PublicEntry
}
const integer = (n: unknown, min = 0): n is number => Number.isSafeInteger(n) && Number(n) >= min
const uuid = (v: unknown): v is string =>
  typeof v === 'string' && /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(v)
const instant = (v: unknown) =>
  typeof v === 'string' && /Z$/.test(v) && Number.isFinite(Date.parse(v))
const invalid = () =>
  new ApiError(502, {
    code: 'PUBLIC_RESUME_CONTRACT_INVALID',
    message: '公开状态或回执无法完整核对，请重新读取。',
  })
const root = '/me/resume-publication'
const base = (id: string) => `/me/experiences/${encodeURIComponent(id)}/publication`
export const validPublicName = (v: string, enabled: boolean) =>
  [...v.trim()].length <= 40 &&
  (!enabled || v.trim().length > 0) &&
  [...v].every((character) => {
    const code = character.codePointAt(0)!
    return code >= 32 && (code < 127 || code > 159)
  })

export function projectProfile(value: unknown): PublicProfile {
  const p = value as PublicProfile | null
  if (
    !p ||
    !integer(p.version) ||
    !integer(p.generation) ||
    p.generation > p.version ||
    typeof p.publicName !== 'string' ||
    typeof p.enabled !== 'boolean' ||
    typeof p.available !== 'boolean' ||
    !validPublicName(p.publicName, p.enabled) ||
    (p.version === 0
      ? p.publicId !== null || p.publicName !== '' || p.enabled || p.generation !== 0
      : !uuid(p.publicId) || p.generation < 1) ||
    (p.enabled ? !['ENABLED', 'RECONFIRM_REQUIRED'].includes(p.state) : p.state !== 'DISABLED') ||
    p.available !== (p.state === 'ENABLED')
  )
    throw invalid()
  return {
    publicId: p.publicId,
    publicName: p.publicName,
    version: p.version,
    generation: p.generation,
    enabled: p.enabled,
    state: p.state,
    available: p.available,
  }
}
export function projectEntry(value: unknown): PublicEntry {
  const e = value as PublicEntry | null
  if (
    !e ||
    !integer(e.version) ||
    (e.awardVerificationSettingsVersion !== undefined &&
      !integer(e.awardVerificationSettingsVersion)) ||
    (e.verificationSettingsVersion !== undefined && !integer(e.verificationSettingsVersion)) ||
    (e.sourceSettingsVersion !== undefined && !integer(e.sourceSettingsVersion)) ||
    typeof e.enabled !== 'boolean' ||
    typeof e.publicAvailable !== 'boolean' ||
    (e.version === 0
      ? e.contentVersion !== null ||
        e.settingsVersion !== null ||
        e.enabled ||
        e.state !== 'NOT_PUBLISHED'
      : !integer(e.contentVersion, 1) ||
        !integer(e.settingsVersion, 1) ||
        (e.enabled
          ? ![
              'PAGE_DISABLED',
              'RECONFIRM_REQUIRED',
              'CONTENT_CHANGED',
              'SETTINGS_CHANGED',
              'PUBLISHED',
            ].includes(e.state)
          : e.state !== 'WITHDRAWN')) ||
    e.publicAvailable !== (e.state === 'PUBLISHED')
  )
    throw invalid()
  return {
    version: e.version,
    contentVersion: e.contentVersion,
    settingsVersion: e.settingsVersion,
    enabled: e.enabled,
    state: e.state,
    publicAvailable: e.publicAvailable,
    sourceSettingsVersion: e.sourceSettingsVersion ?? 0,
    verificationSettingsVersion: e.verificationSettingsVersion ?? 0,
    awardVerificationSettingsVersion: e.awardVerificationSettingsVersion ?? 0,
  }
}
export const publicResumeApi = {
  async profile() {
    return projectProfile((await http.get<{ data: unknown }>(root)).data.data)
  },
  async context(id: string): Promise<PublishContext> {
    const preview = await publicationApi.context(id)
    const profile = await publicResumeApi.profile()
    const entry = projectEntry((await http.get<{ data: unknown }>(base(id))).data.data)
    const source = await sourceApi.read(id)
    const verification = await verificationApi.read(id)
    const awardVerification = await awardVerificationApi.read(id)
    if (
      entry.publicAvailable &&
      (!profile.available ||
        preview.settings.state !== 'PREPARED' ||
        entry.contentVersion !== preview.currentVersion ||
        entry.settingsVersion !== preview.settings.version ||
        entry.sourceSettingsVersion !== source.version ||
        entry.verificationSettingsVersion !== verification.version ||
        entry.awardVerificationSettingsVersion !== awardVerification.version)
    )
      throw invalid()
    return { preview, profile, entry, source, verification, awardVerification }
  },
  async saveProfile(input: PublicProfileInput, key: string) {
    const r = (
      await http.post<{
        data: {
          publicId: string
          version: number
          generation: number
          enabled: boolean
          recordedAt: string
        }
      }>(root, input, { headers: { 'Idempotency-Key': key } })
    ).data.data
    if (
      !r ||
      !uuid(r.publicId) ||
      !integer(r.version, 1) ||
      r.version !== input.expectedVersion + 1 ||
      !integer(r.generation, 1) ||
      r.generation > r.version ||
      r.enabled !== input.enabled ||
      !instant(r.recordedAt)
    )
      throw invalid()
    return {
      publicId: r.publicId,
      version: r.version,
      generation: r.generation,
      enabled: r.enabled,
    }
  },
  async writeEntry(
    id: string,
    input: PublicEntryInput | { expectedVersion: number },
    key: string,
    publish: boolean,
  ) {
    const r = (
      await http.post<{
        data: {
          version: number
          contentVersion: number
          settingsVersion: number
          sourceSettingsVersion?: number
          verificationSettingsVersion?: number
          awardVerificationSettingsVersion?: number
          enabled: boolean
          recordedAt: string
        }
      }>(base(id) + (publish ? '' : '/withdraw'), input, { headers: { 'Idempotency-Key': key } })
    ).data.data
    if (
      !r ||
      !integer(r.version, 1) ||
      r.version !== input.expectedVersion + 1 ||
      !integer(r.contentVersion, 1) ||
      !integer(r.settingsVersion, 1) ||
      (r.awardVerificationSettingsVersion !== undefined &&
        !integer(r.awardVerificationSettingsVersion)) ||
      (r.verificationSettingsVersion !== undefined && !integer(r.verificationSettingsVersion)) ||
      (r.sourceSettingsVersion !== undefined && !integer(r.sourceSettingsVersion)) ||
      r.enabled !== publish ||
      !instant(r.recordedAt) ||
      (publish &&
        (!('expectedContentVersion' in input) ||
          r.contentVersion !== input.expectedContentVersion ||
          r.settingsVersion !== input.expectedSettingsVersion ||
          (r.sourceSettingsVersion ?? 0) !== (input.expectedSourceSettingsVersion ?? 0) ||
          (r.verificationSettingsVersion ?? 0) !==
            (input.expectedVerificationSettingsVersion ?? 0) ||
          (r.awardVerificationSettingsVersion ?? 0) !==
            (input.expectedAwardVerificationSettingsVersion ?? 0)))
    )
      throw invalid()
    return {
      version: r.version,
      contentVersion: r.contentVersion,
      settingsVersion: r.settingsVersion,
      enabled: r.enabled,
    }
  },
  async page(id: string, page = 1, size = 20) {
    const r = (
      await http.get<{
        data: {
          publicId: string
          publicName: string
          items: unknown[]
          reviewSummary?: unknown
          total: number
          page: number
          size: number
        }
      }>(`/resumes/${encodeURIComponent(id)}`, { params: { page, size } })
    ).data.data
    if (
      !r ||
      !uuid(r.publicId) ||
      r.publicId !== id ||
      typeof r.publicName !== 'string' ||
      !validPublicName(r.publicName, true) ||
      !integer(r.total) ||
      r.page !== page ||
      r.size !== size ||
      !Array.isArray(r.items) ||
      r.items.length !== Math.min(size, Math.max(0, r.total - (page - 1) * size))
    )
      throw invalid()
    const items = r.items.map((value) => {
      if (!value || typeof value !== 'object') throw invalid()
      const c = value as Record<string, unknown>
      const fields: PublicationField[] = ['AWARDS']
      for (const [field, key] of [
        ['ROLE', 'roleText'],
        ['RESULT', 'resultText'],
        ['START_DATE', 'startDate'],
        ['END_DATE', 'endDate'],
      ] as const)
        if (c[key] !== null) fields.push(field)
      const content = projectContent(value, {
        version: 1,
        contentVersion: 1,
        enabled: true,
        state: 'PREPARED',
        fields,
        publicAvailable: false,
      })
      if (!content) throw invalid()
      const awards: (PublicationContent['awards'][number] & {
        verification?: AwardVerificationSummary | null
      })[] = content.awards.map((award, index) => ({
        ...award,
        verification: projectAwardVerification(
          (c.awards as Record<string, unknown>[])[index]?.verification,
        ),
      }))
      return {
        ...content,
        awards,
        source: projectSource(c.source),
        verification: projectVerification(c.verification),
      }
    })
    return {
      publicId: r.publicId,
      publicName: r.publicName,
      items,
      total: r.total,
      page,
      size,
      ...(r.reviewSummary ? { reviewSummary: parseSummary(r.reviewSummary) } : {}),
    }
  },
}
