export const domains = {
  ACADEMIC: '学术知识',
  TECHNOLOGY: '科技创新',
  ENTREPRENEURSHIP: '创新创业',
  ARTS: '艺术设计',
  SPORTS: '体育竞技',
  ESPORTS: '电竞',
  OTHER: '其他竞赛',
}
export interface ExperienceInput {
  title: string
  categoryCode: string
  roleText: string
  resultText: string
  startDate: string | null
  endDate: string | null
}
export interface Experience extends ExperienceInput {
  id: string
  version: number
  visibility: 'PRIVATE'
  sourceType: 'USER_CLAIM'
  createdAt: string
}
export interface ExperiencePage {
  items: Experience[]
  total: number
  page: number
  size: number
}
export interface ExperienceUpdate {
  expectedVersion: number
  content: ExperienceInput
}
export interface ExperienceRevision extends ExperienceInput {
  version: number
  sourceType: 'USER_CLAIM'
  recordedAt: string
}
export interface ExperienceHistory {
  items: ExperienceRevision[]
  total: number
  page: number
  size: number
}
export function validRevision(v: unknown): v is ExperienceRevision {
  if (!v || typeof v !== 'object') return false
  const x = v as ExperienceRevision
  return validExperience({
    ...x,
    id: '00000000-0000-4000-8000-000000000000',
    visibility: 'PRIVATE',
    createdAt: x.recordedAt,
  })
}
export const emptyInput = (): ExperienceInput => ({
  title: '',
  categoryCode: '',
  roleText: '',
  resultText: '',
  startDate: null,
  endDate: null,
})
export const dateValid = (s: unknown): boolean => {
  if (s === null) return true
  if (typeof s !== 'string' || !/^[1-9][0-9]{3}-[0-9]{2}-[0-9]{2}$/.test(s)) return false
  const d = new Date(s + 'T00:00:00Z')
  return Number.isFinite(d.getTime()) && d.toISOString().slice(0, 10) === s
}
export function normalized(v: ExperienceInput): ExperienceInput {
  return {
    title: v.title.trim(),
    categoryCode: v.categoryCode,
    roleText: v.roleText.trim(),
    resultText: v.resultText.trim(),
    startDate: v.startDate || null,
    endDate: v.endDate || null,
  }
}
export function issues(v: ExperienceInput): string[] {
  const r: string[] = []
  for (const [key, label, max] of [
    ['title', '标题', 100],
    ['roleText', '角色', 200],
    ['resultText', '成果', 2000],
  ] as const) {
    const text = v[key].trim()
    if (
      (key === 'title' && !text) ||
      [...text].length > max ||
      [...text].some((ch) => {
        const n = ch.codePointAt(0)!
        return (n < 32 || (n >= 127 && n <= 159)) && n !== 9 && n !== 10
      })
    )
      r.push(`${label}格式不正确，请检查字数或控制字符。`)
  }
  if (!Object.hasOwn(domains, v.categoryCode)) r.push('请选择一个竞赛领域。')
  if (
    !dateValid(v.startDate || null) ||
    !dateValid(v.endDate || null) ||
    (v.startDate && v.endDate && v.startDate > v.endDate)
  )
    r.push('请填写有效日期，开始日期不能晚于结束日期。')
  return r
}
export function validExperience(v: unknown): v is Experience {
  if (!v || typeof v !== 'object') return false
  const x = v as Experience
  return (
    typeof x.id === 'string' &&
    /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(x.id) &&
    Number.isSafeInteger(x.version) &&
    x.version >= 1 &&
    x.visibility === 'PRIVATE' &&
    x.sourceType === 'USER_CLAIM' &&
    typeof x.title === 'string' &&
    typeof x.roleText === 'string' &&
    typeof x.resultText === 'string' &&
    typeof x.categoryCode === 'string' &&
    dateValid(x.startDate) &&
    dateValid(x.endDate) &&
    !issues(x).length &&
    typeof x.createdAt === 'string' &&
    /Z$/.test(x.createdAt) &&
    Number.isFinite(Date.parse(x.createdAt))
  )
}
export function project(x: Experience): Experience {
  return {
    ...normalized(x),
    id: x.id,
    version: x.version,
    visibility: 'PRIVATE',
    sourceType: 'USER_CLAIM',
    createdAt: x.createdAt,
  }
}
