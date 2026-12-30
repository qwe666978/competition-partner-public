import { esportsEnabled } from '../../release/features'
import { http } from '../../../api/http'

export const categories = {
  ACADEMIC: '学术知识',
  TECHNOLOGY: '科技创新',
  ENTREPRENEURSHIP: '创新创业',
  ARTS: '艺术设计',
  SPORTS: '体育竞技',
  ESPORTS: '电竞',
}
export const sorts = {
  SCORE_DESC: '合作适配度',
  APPROVED_DESC: '最新审核',
  DEADLINE_ASC: '即将截止',
}
export const labels: Record<string, string> = {
  RANKED: '可计算合作适配',
  INSUFFICIENT_PROFILE: '资料不足',
  NEEDS_CONFIRMATION: '合作条件待确认',
  S: '技能互补',
  T: '共同时间',
  G: '合作目标',
  E: '自填经验',
  L: '合作方式与城市',
  P: '合作偏好',
  Rpos: '位置意愿',
  V: '自述水平',
  Venu: '可达场地',
  Rank: '赛季段位',
  C: '沟通偏好',
}
export interface Item {
  userId: string | null
  teamId: string
  positionCode: string
  recruitmentVersion: number
  teamName: string
  positionTitle: string
  categoryCode: string
  status: string
  score: number | null
  coverage: number | null
  parts: { feature: string; weight: number; known: boolean; contribution: number | null }[]
  reasons: string[]
  missing: string[]
  confirmation: string
  officialEligibility: string
  ruleVersion: string
  policyVersion: string
  evaluatedAt: string
}
export type EmptyReason = 'NO_PUBLIC_POSITIONS' | 'NO_AVAILABLE_MATCH' | 'NO_VISIBLE_CANDIDATES'
export interface Page {
  emptyReason?: EmptyReason | null
  items: Item[]
  nextCursor: string | null
  hasMore: boolean
  evaluatedAt: string
  policyVersion: string
  notice: string
}
const object = (v: unknown): v is Record<string, unknown> =>
  !!v && typeof v === 'object' && !Array.isArray(v)
const numeric = (v: unknown, max: number) =>
  typeof v === 'number' && Number.isFinite(v) && v >= 0 && v <= max
const id = (v: unknown) => typeof v === 'string' && /^[1-9][0-9]{0,18}$/.test(v)
const strings = (v: unknown): v is string[] =>
  Array.isArray(v) && v.every((x) => typeof x === 'string')
export function parsePage(value: unknown): Page {
  if (
    !object(value) ||
    !Array.isArray(value.items) ||
    value.items.length > 20 ||
    (value.emptyReason != null &&
      (value.items.length !== 0 ||
        !['NO_PUBLIC_POSITIONS', 'NO_AVAILABLE_MATCH', 'NO_VISIBLE_CANDIDATES'].includes(
          value.emptyReason as string,
        ))) ||
    typeof value.hasMore !== 'boolean' ||
    !(value.nextCursor === null || typeof value.nextCursor === 'string') ||
    value.hasMore !== (typeof value.nextCursor === 'string') ||
    !['evaluatedAt', 'policyVersion', 'notice'].every((k) => typeof value[k] === 'string')
  )
    throw new Error('推荐响应格式不正确')
  for (const item of value.items) {
    if (
      !object(item) ||
      !id(item.teamId) ||
      !(item.userId === null || id(item.userId)) ||
      typeof item.recruitmentVersion !== 'number' ||
      !Number.isSafeInteger(item.recruitmentVersion) ||
      item.recruitmentVersion < 1 ||
      ![
        'positionCode',
        'teamName',
        'positionTitle',
        'categoryCode',
        'status',
        'confirmation',
        'officialEligibility',
        'ruleVersion',
        'policyVersion',
        'evaluatedAt',
      ].every((k) => typeof item[k] === 'string') ||
      !['RANKED', 'INSUFFICIENT_PROFILE', 'NEEDS_CONFIRMATION'].includes(item.status as string) ||
      (item.categoryCode === 'ESPORTS' && !esportsEnabled.value) ||
      !Object.hasOwn(categories, item.categoryCode as string) ||
      !strings(item.reasons) ||
      !strings(item.missing) ||
      !Array.isArray(item.parts)
    )
      throw new Error('推荐条目格式不正确')
    const ranked = item.status === 'RANKED',
      covered = ranked || item.status === 'INSUFFICIENT_PROFILE'
    if (
      (ranked ? !numeric(item.score, 100) : item.score !== null) ||
      (covered ? !numeric(item.coverage, 1) : item.coverage !== null) ||
      (ranked && (item.coverage as number) < 0.6)
    )
      throw new Error('推荐分数与分区不一致')
    for (const part of item.parts)
      if (
        !object(part) ||
        typeof part.feature !== 'string' ||
        !numeric(part.weight, 1) ||
        typeof part.known !== 'boolean' ||
        (ranked ? !numeric(part.contribution, 100) : part.contribution !== null)
      )
        throw new Error('推荐解释格式不正确')
  }
  return value as unknown as Page
}
export async function readRecommendations(
  team: string | undefined,
  code: string | undefined,
  params: Record<string, string>,
) {
  const path =
    team && code
      ? `/me/teams/${encodeURIComponent(team)}/recommendations/${encodeURIComponent(code)}`
      : '/me/recommendations/positions'
  return parsePage((await http.get<{ data: unknown }>(path, { params })).data.data)
}
export async function readPositions(team: string) {
  const result = (
    await http.get<{
      data: { teamId: string; items: { code: string; title: string; recruitmentVersion: number }[] }
    }>(`/me/teams/${encodeURIComponent(team)}/recommendation-positions`)
  ).data.data
  if (
    !id(result.teamId) ||
    !Array.isArray(result.items) ||
    result.items.some(
      (i) =>
        typeof i.code !== 'string' ||
        !/^[A-Za-z0-9_-]{1,40}$/.test(i.code) ||
        typeof i.title !== 'string' ||
        !Number.isSafeInteger(i.recruitmentVersion) ||
        i.recruitmentVersion < 1,
    )
  )
    throw new Error('岗位响应格式不正确')
  return result
}
