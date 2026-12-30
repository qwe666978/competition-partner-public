export const policy = 'EXPERIENCE_MATCHING_SETTINGS_V1' as const
export const categories = [
  'ACADEMIC',
  'TECHNOLOGY',
  'ENTREPRENEURSHIP',
  'ARTS',
  'SPORTS',
  'ESPORTS',
  'OTHER',
] as const
export type Category = (typeof categories)[number]
export const labels: Record<Category, string> = {
  ACADEMIC: '学术知识',
  TECHNOLOGY: '科技创新',
  ENTREPRENEURSHIP: '创新创业',
  ARTS: '艺术设计',
  SPORTS: '体育竞技',
  ESPORTS: '电竞竞技',
  OTHER: '其他竞赛',
}
export interface DomainState {
  categoryCode: Category
  state: 'UNDECLARED' | 'DECLARED_ZERO' | 'SELF_REPORTED'
  count: number | null
}
export interface Choice {
  useForMatching: boolean
  displaySummary: boolean
  zeroExperienceDomains: Category[]
}
export interface Settings {
  policyVersion: typeof policy
  version: number
  useForMatching: boolean
  displaySummary: boolean
  domains: DomainState[]
}
export interface Command extends Choice {
  policyVersion: typeof policy
  expectedVersion: number
  confirmed: true
}
export interface Receipt extends Choice {
  policyVersion: typeof policy
  version: number
}
const keys = (value: object, expected: string[]) =>
  Object.keys(value).sort().join(',') === expected.sort().join(',')
export function zeros(value: unknown): value is Category[] {
  return (
    Array.isArray(value) &&
    value.length <= categories.length &&
    value.every((c) => categories.includes(c)) &&
    new Set(value).size === value.length
  )
}
export const ordered = (values: Category[]) => categories.filter((c) => values.includes(c))
export function validChoice(value: Choice) {
  return (
    typeof value.useForMatching === 'boolean' &&
    typeof value.displaySummary === 'boolean' &&
    (!value.displaySummary || value.useForMatching) &&
    zeros(value.zeroExperienceDomains)
  )
}
export function validSettings(value: unknown): value is Settings {
  if (!value || typeof value !== 'object') return false
  const v = value as Settings
  return (
    keys(v, ['policyVersion', 'version', 'useForMatching', 'displaySummary', 'domains']) &&
    v.policyVersion === policy &&
    Number.isSafeInteger(v.version) &&
    v.version >= 0 &&
    typeof v.useForMatching === 'boolean' &&
    typeof v.displaySummary === 'boolean' &&
    (!v.displaySummary || v.useForMatching) &&
    (v.version !== 0 || (!v.useForMatching && !v.displaySummary)) &&
    Array.isArray(v.domains) &&
    v.domains.length === categories.length &&
    v.domains.every(
      (d, i) =>
        !!d &&
        keys(d, ['categoryCode', 'state', 'count']) &&
        d.categoryCode === categories[i] &&
        ((d.state === 'UNDECLARED' && d.count === null) ||
          (d.state === 'DECLARED_ZERO' && d.count === 0 && v.version > 0) ||
          (d.state === 'SELF_REPORTED' && Number.isSafeInteger(d.count) && d.count! > 0)),
    )
  )
}
export function toChoice(value: Settings): Choice {
  return {
    useForMatching: value.useForMatching,
    displaySummary: value.displaySummary,
    zeroExperienceDomains: value.domains
      .filter((d) => d.state === 'DECLARED_ZERO')
      .map((d) => d.categoryCode),
  }
}
export function command(value: Settings, choice: Choice): Command {
  if (
    !validSettings(value) ||
    value.version >= Number.MAX_SAFE_INTEGER ||
    !validChoice(choice) ||
    value.domains.some(
      (d) => d.state === 'SELF_REPORTED' && choice.zeroExperienceDomains.includes(d.categoryCode),
    )
  )
    throw new Error('请核对版本、授权和零声明后保存。')
  return {
    policyVersion: policy,
    expectedVersion: value.version,
    useForMatching: choice.useForMatching,
    displaySummary: choice.displaySummary,
    zeroExperienceDomains: ordered(choice.zeroExperienceDomains),
    confirmed: true,
  }
}
export function validReceipt(value: unknown, body: Command): value is Receipt {
  if (!value || typeof value !== 'object') return false
  const v = value as Receipt
  return (
    keys(v, [
      'policyVersion',
      'version',
      'useForMatching',
      'displaySummary',
      'zeroExperienceDomains',
    ]) &&
    v.policyVersion === policy &&
    Number.isSafeInteger(v.version) &&
    v.version === body.expectedVersion + 1 &&
    validChoice(v) &&
    v.useForMatching === body.useForMatching &&
    v.displaySummary === body.displaySummary &&
    JSON.stringify(v.zeroExperienceDomains) === JSON.stringify(body.zeroExperienceDomains)
  )
}
