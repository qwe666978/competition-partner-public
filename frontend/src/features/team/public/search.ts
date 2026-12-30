export interface RecruitmentFilters {
  q: string
  positionQ?: string
  skillId?: string
  vacancyOnly?: string
  categoryCode?: string
  cooperationMode: string
  sort: string
}
export const emptyRecruitmentFilters = (): RecruitmentFilters => ({
  q: '',
  positionQ: '',
  skillId: '',
  vacancyOnly: '',
  categoryCode: '',
  cooperationMode: '',
  sort: 'APPROVED_DESC',
})
export function validateRecruitmentFilters(value: RecruitmentFilters): string {
  if (value.categoryCode && !/^[A-Z][A-Z0-9_]{0,31}$/.test(value.categoryCode))
    return '赛事分类编码不正确，请重置分类条件。'
  if (!['', 'true', 'false'].includes(value.vacancyOnly ?? ''))
    return '岗位空缺条件不正确，请重置条件。'
  if (
    value.skillId &&
    (!/^[1-9][0-9]{0,18}$/.test(value.skillId) || BigInt(value.skillId) > 9223372036854775807n)
  )
    return '技能编号应为有效的正整数，请重置技能条件。'
  if (
    [value.q, value.positionQ ?? ''].some(
      (text) =>
        Array.from(text.trim()).length > 100 ||
        Array.from(text).some((c) => {
          const code = c.codePointAt(0)!
          return code < 32 || (code >= 127 && code <= 159)
        }),
    )
  )
    return '团队或岗位关键词最多100个字符，不能包含控制字符。'
  if (!['', 'ONLINE', 'OFFLINE', 'HYBRID'].includes(value.cooperationMode))
    return '合作方式不正确。'
  if (!['APPROVED_DESC', 'DEADLINE_ASC'].includes(value.sort)) return '排序方式不正确。'
  return ''
}
export function readRecruitmentFilters(query: Record<string, unknown>): {
  value: RecruitmentFilters
  error: string
} {
  const value = emptyRecruitmentFilters()
  for (const [key, input] of Object.entries(query)) {
    if (
      ![
        'page',
        'q',
        'positionQ',
        'skillId',
        'vacancyOnly',
        'categoryCode',
        'cooperationMode',
        'sort',
      ].includes(key)
    )
      return { value, error: '网址包含不支持的筛选参数，请重置条件。' }
    if (key === 'page') continue
    if (typeof input !== 'string' || !input.trim())
      return { value, error: '筛选参数不能重复或为空，请重置条件。' }
    value[key as keyof RecruitmentFilters] = input
  }
  return { value, error: validateRecruitmentFilters(value) }
}
export function recruitmentQuery(value: RecruitmentFilters, page = 1): Record<string, string> {
  return {
    ...(value.q.trim() ? { q: value.q.trim() } : {}),
    ...(value.positionQ?.trim() ? { positionQ: value.positionQ.trim() } : {}),
    ...(value.skillId ? { skillId: value.skillId } : {}),
    ...(value.vacancyOnly ? { vacancyOnly: value.vacancyOnly } : {}),
    ...(value.categoryCode ? { categoryCode: value.categoryCode } : {}),
    ...(value.cooperationMode ? { cooperationMode: value.cooperationMode } : {}),
    ...(value.sort !== 'APPROVED_DESC' ? { sort: value.sort } : {}),
    ...(page !== 1 ? { page: String(page) } : {}),
  }
}
