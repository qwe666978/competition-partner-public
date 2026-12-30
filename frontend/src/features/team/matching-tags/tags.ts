// V37 freezes these code meanings in recruitment snapshots; never infer them from free text.
export const goalLabels: Record<string, string> = {
  LEARNING: '学习成长',
  AWARD: '争取奖项',
  PORTFOLIO: '完成作品',
  LONG_TERM: '长期合作',
}
export const preferenceLabels: Record<string, string> = {
  STRUCTURED: '明确分工和计划',
  FLEXIBLE: '灵活安排',
  REGULAR_UPDATES: '定期同步进度',
  ASYNC: '接受异步协作',
}
export interface MatchingTags {
  goals: string[]
  cooperationPreferences: string[]
}
const selection = (value: unknown, allowed: Record<string, string>): value is string[] =>
  Array.isArray(value) &&
  value.length <= 4 &&
  new Set(value).size === value.length &&
  value.every((code) => typeof code === 'string' && Object.hasOwn(allowed, code))
export function isMatchingTags(value: unknown): value is MatchingTags {
  if (!value || typeof value !== 'object') return false
  const fields = value as MatchingTags
  return (
    selection(fields.goals, goalLabels) &&
    selection(fields.cooperationPreferences, preferenceLabels)
  )
}
export const canonicalTags = (tags: MatchingTags): MatchingTags => ({
  goals: [...tags.goals].sort(),
  cooperationPreferences: [...tags.cooperationPreferences].sort(),
})
