import { esportsEnabled } from '../../release/features'
import { ApiError, http } from '../../../api/http'
import { context, type Preview } from '../matching-preview/api'

export const categories = {
  ACADEMIC: '学术知识',
  TECHNOLOGY: '科技创新',
  ENTREPRENEURSHIP: '创新创业',
  ARTS: '艺术设计',
  SPORTS: '体育竞技',
  ESPORTS: '电竞',
}
export const sorts = { APPROVED_DESC: '最新审核', DEADLINE_ASC: '即将截止' }
export interface Filters {
  sort: keyof typeof sorts
  categoryCode?: keyof typeof categories
  cursor?: string
}
export interface Candidate {
  teamName: string
  positionTitle: string
  preview: Preview
}
export interface CandidatePage {
  items: Candidate[]
  nextCursor: string | null
  hasMore: boolean
  notice: string
}
const cursorValid = (v: unknown): v is string =>
  typeof v === 'string' && /^[A-Za-z0-9_-]{1,256}$/.test(v)
export function filters(query: Record<string, unknown>): Filters {
  const sort = query.sort ?? 'APPROVED_DESC',
    category = query.categoryCode,
    cursor = query.cursor
  if (
    Object.keys(query).some((k) => !['sort', 'categoryCode', 'cursor'].includes(k)) ||
    typeof sort !== 'string' ||
    !Object.hasOwn(sorts, sort) ||
    (category !== undefined &&
      (typeof category !== 'string' ||
        !Object.hasOwn(categories, category) ||
        (category === 'ESPORTS' && !esportsEnabled.value))) ||
    (cursor !== undefined && !cursorValid(cursor))
  )
    throw new ApiError(400, { code: 'INVALID_FILTER', message: '筛选或续查地址无效，请从头读取。' })
  return {
    sort: sort as Filters['sort'],
    ...(category === undefined ? {} : { categoryCode: category as Filters['categoryCode'] }),
    ...(cursor === undefined ? {} : { cursor }),
  }
}
function object(v: unknown, keys: string[]): v is Record<string, unknown> {
  return (
    !!v &&
    typeof v === 'object' &&
    !Array.isArray(v) &&
    Object.keys(v).length === keys.length &&
    keys.every((k) => Object.hasOwn(v, k))
  )
}
function text(v: unknown, max: number): v is string {
  return typeof v === 'string' && !!v.trim() && [...v].length <= max
}
function invalid() {
  return new ApiError(502, {
    code: 'CANDIDATE_CONTRACT_INVALID',
    message: '岗位结果无法完整核对，请重新读取；不会显示未经确认的数据。',
  })
}
export async function readCandidates(input: Filters): Promise<CandidatePage> {
  const value: unknown = (
    await http.get('/me/matches/positions', {
      params: filters(input as unknown as Record<string, unknown>),
    })
  ).data.data
  if (
    !object(value, ['items', 'nextCursor', 'hasMore', 'notice']) ||
    !Array.isArray(value.items) ||
    value.items.length > 20 ||
    typeof value.hasMore !== 'boolean' ||
    !text(value.notice, 500) ||
    (value.hasMore
      ? !cursorValid(value.nextCursor) || value.nextCursor === input.cursor
      : value.nextCursor !== null)
  )
    throw invalid()
  const seen = new Set<string>()
  for (const item of value.items) {
    if (
      !object(item, ['teamName', 'positionTitle', 'preview']) ||
      !text(item.teamName, 100) ||
      !text(item.positionTitle, 100) ||
      !object(item.preview, [
        'teamId',
        'recruitmentVersion',
        'positionCode',
        'evaluatedAt',
        'ruleVersion',
        'status',
        'message',
      ])
    )
      throw invalid()
    const p = item.preview
    if (
      typeof p.recruitmentVersion !== 'number' ||
      !Number.isSafeInteger(p.recruitmentVersion) ||
      p.status !== 'NEEDS_CONFIRMATION' ||
      p.ruleVersion !== 'rule-v1' ||
      typeof p.evaluatedAt !== 'string' ||
      !/^\d{4}-\d{2}-\d{2}T.*Z$/.test(p.evaluatedAt) ||
      !Number.isFinite(Date.parse(p.evaluatedAt)) ||
      !text(p.message, 500)
    )
      throw invalid()
    try {
      context(p.teamId, p.positionCode, {
        expectedRecruitmentVersion: String(p.recruitmentVersion),
      })
    } catch {
      throw invalid()
    }
    const key = `${p.teamId}/${p.positionCode}`
    if (seen.has(key)) throw invalid()
    seen.add(key)
  }
  return value as unknown as CandidatePage
}
