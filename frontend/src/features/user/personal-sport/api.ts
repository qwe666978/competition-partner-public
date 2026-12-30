import { ApiError, http } from '../../../api/http'
import {
  validVersion,
  validId,
  validIntent,
  ordered,
  type Preference,
  type Intent,
  type Consent,
  type Catalog,
  type Sport,
} from './model'
const invalid = () =>
  new ApiError(502, {
    code: 'SPORT_SETTINGS_CONTRACT_INVALID',
    message: '运动设置响应无法核对，请重新读取服务器状态。',
  })
const keys = (v: object, expected: string) => Object.keys(v).sort().join(',') === expected
function sport(v: unknown): v is Sport {
  if (!v || typeof v !== 'object') return false
  const s = v as Sport
  return (
    validId(s.id) &&
    typeof s.code === 'string' &&
    /^[A-Z][A-Z0-9_]{1,39}$/.test(s.code) &&
    typeof s.name === 'string' &&
    !!s.name.trim() &&
    s.name.length <= 60
  )
}
function preference(v: unknown): Preference {
  if (!v || typeof v !== 'object') throw invalid()
  const p = v as Preference
  if (
    !keys(p, 'mode,sports,version') ||
    !validVersion(p.version) ||
    !Array.isArray(p.sports) ||
    !p.sports.every(
      (s) => sport(s) && keys(s, 'code,enabled,id,name') && typeof s.enabled === 'boolean',
    ) ||
    !validIntent({ mode: p.mode, sportIds: p.sports.map((s) => s.id) }) ||
    (p.version === 0 && p.mode !== 'UNKNOWN')
  )
    throw invalid()
  return structuredClone(p)
}
function consent(v: unknown): Consent {
  if (!v || typeof v !== 'object') throw invalid()
  const c = v as Consent
  if (
    !keys(c, 'useForMatching,version') ||
    !validVersion(c.version) ||
    typeof c.useForMatching !== 'boolean' ||
    (c.version === 0 && c.useForMatching)
  )
    throw invalid()
  return { ...c }
}
function editable(v: number) {
  if (!validVersion(v) || v >= Number.MAX_SAFE_INTEGER)
    throw new Error('请重新读取可安全编辑的版本。')
}
export const sportSettingsApi = {
  async readIntent() {
    return preference((await http.get('/me/sport-preference')).data.data)
  },
  async saveIntent(version: number, choice: Intent) {
    editable(version)
    if (!validIntent(choice)) throw new Error('请选择1～5个运动项目，或明确未填写/暂无意愿。')
    const body = { expectedVersion: version, mode: choice.mode, sportIds: ordered(choice.sportIds) }
    const p = preference((await http.put('/me/sport-preference', body)).data.data)
    if (
      p.version !== version + 1 ||
      p.mode !== body.mode ||
      ordered(p.sports.map((s) => s.id)).join(',') !== body.sportIds.join(',')
    )
      throw invalid()
    return p
  },
  async readConsent() {
    return consent((await http.get('/me/sport-matching-consent')).data.data)
  },
  async saveConsent(version: number, useForMatching: boolean) {
    editable(version)
    if (typeof useForMatching !== 'boolean') throw new Error('请核对授权选择。')
    const c = consent(
      (await http.put('/me/sport-matching-consent', { expectedVersion: version, useForMatching }))
        .data.data,
    )
    if (c.version !== version + 1 || c.useForMatching !== useForMatching) throw invalid()
    return c
  },
  async catalog(page: number, keyword: string): Promise<Catalog> {
    const p: Catalog = (await http.get('/matching-sports', { params: { page, size: 20, keyword } }))
      .data.data
    if (
      !p ||
      !keys(p, 'items,page,size,total') ||
      p.page !== page ||
      p.size !== 20 ||
      !validVersion(p.total) ||
      !Array.isArray(p.items) ||
      p.items.length > 20 ||
      !p.items.every((s) => sport(s) && keys(s, 'code,id,name')) ||
      new Set(p.items.map((s) => s.id)).size !== p.items.length
    )
      throw invalid()
    return structuredClone(p)
  },
}
