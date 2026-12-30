import { dateValid } from './model'
export interface AwardInput {
  name: string
  levelText: string
  awardedOn: string | null
}
export interface Award extends AwardInput {
  awardId: string
  sourceType: 'USER_CLAIM'
  createdAt: string
}
export interface AwardView {
  experienceId: string
  version: number
  awards: Award[]
}
export interface AwardAdd extends AwardInput {
  expectedVersion: number
}
export const emptyAward = (): AwardInput => ({ name: '', levelText: '', awardedOn: null })
export const normalizeAward = (v: AwardInput): AwardInput => ({
  name: v.name.trim(),
  levelText: v.levelText.trim(),
  awardedOn: v.awardedOn || null,
})
export function awardIssues(v: AwardInput): string[] {
  const errors: string[] = []
  for (const [key, label] of [
    ['name', '奖项名称'],
    ['levelText', '等级说明'],
  ] as const) {
    if (
      (key === 'name' && !v[key].trim()) ||
      [...v[key].trim()].length > 100 ||
      [...v[key]].some((c) => {
        const n = c.codePointAt(0)!
        return n < 32 || (n >= 127 && n <= 159)
      })
    )
      errors.push(`${label}最多100字，名称不能为空，不能包含控制字符。`)
  }
  if (!dateValid(v.awardedOn || null))
    errors.push('获奖日期须为1000～9999年的有效日期，也可以留空。')
  return errors
}
export function validAward(v: unknown): v is Award {
  if (!v || typeof v !== 'object') return false
  const a = v as Award
  return (
    typeof a.awardId === 'string' &&
    /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(a.awardId) &&
    typeof a.name === 'string' &&
    typeof a.levelText === 'string' &&
    dateValid(a.awardedOn) &&
    !awardIssues(a).length &&
    a.sourceType === 'USER_CLAIM' &&
    typeof a.createdAt === 'string' &&
    /Z$/.test(a.createdAt) &&
    Number.isFinite(Date.parse(a.createdAt))
  )
}
export function validAwardView(v: unknown, id: string, version?: number): v is AwardView {
  if (!v || typeof v !== 'object') return false
  const x = v as AwardView
  return (
    x.experienceId === id &&
    Number.isSafeInteger(x.version) &&
    x.version >= 1 &&
    (version === undefined || version === x.version) &&
    Array.isArray(x.awards) &&
    x.awards.length <= 100 &&
    x.awards.every(validAward) &&
    new Set(x.awards.map((a) => a.awardId)).size === x.awards.length
  )
}
export const awardFields = (a: Award): Award => ({
  awardId: a.awardId,
  name: a.name,
  levelText: a.levelText,
  awardedOn: a.awardedOn,
  sourceType: 'USER_CLAIM',
  createdAt: a.createdAt,
})
export const awardViewFields = (v: AwardView): AwardView => ({
  experienceId: v.experienceId,
  version: v.version,
  awards: v.awards.map(awardFields),
})
