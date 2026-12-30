import { deadlineMicros } from './deadlines'
import type { LocationQuery, LocationQueryRaw } from 'vue-router'
import type { DiscoveryFilters } from './types'
import { eventProgressLabels } from '../progress/labels'

export const defaultFilters = (): DiscoveryFilters => ({
  page: 1,
  q: '',
  categoryCode: '',
  entryMode: '',
  teamCreatable: '',
  locationMode: '',
  location: '',
  registrationStatus: '',
  eventProgress: '',
  closesFrom: '',
  closesBefore: '',
  sort: 'VERIFIED_DESC',
})
export const registrationLabels: Record<string, string> = {
  UNKNOWN: '时间待核实',
  NOT_OPEN: '尚未开始报名',
  OPEN: '报名时间窗口内',
  CLOSED: '报名时间已截止',
  SUSPENDED: '官方公告暂停报名（已审记录）',
}
export function validateFilters(value: DiscoveryFilters): string {
  if (!Number.isSafeInteger(value.page) || value.page < 1 || value.page > 2147483647)
    return '页码必须是有效正整数。'
  if (Array.from(value.q.trim()).length > 100 || Array.from(value.location.trim()).length > 100)
    return '关键词和地点关键词最多各100个字符。'
  const enums: [string, string[], string][] = [
    [value.entryMode, ['INDIVIDUAL', 'TEAM'], '参赛方式'],
    [value.teamCreatable, ['true', 'false'], '建队'],
    [value.locationMode, ['ONLINE', 'OFFLINE', 'HYBRID'], '举办方式'],
    [value.registrationStatus, Object.keys(registrationLabels), '报名时间状态'],
    [value.eventProgress, Object.keys(eventProgressLabels), '赛事进行状态'],
    [value.sort, ['VERIFIED_DESC', 'DEADLINE_ASC'], '排序'],
  ]
  for (const [input, accepted, label] of enums)
    if (input && !accepted.includes(input)) return `${label}筛选值不正确。`
  if (value.teamCreatable === 'true' && value.entryMode === 'INDIVIDUAL')
    return '个人赛不能建队，请调整参赛方式或取消建队筛选。'
  if (value.categoryCode && !/^[A-Z_]{1,32}$/.test(value.categoryCode))
    return '竞赛分类筛选值不正确。'
  const from = deadlineMicros(value.closesFrom)
  const before = deadlineMicros(value.closesBefore)
  if ((value.closesFrom && from === null) || (value.closesBefore && before === null))
    return '截止区间时间无效，请重新选择日期或清空时间。'
  if (from !== null && before !== null && from >= before) return '截止区间的起点必须早于上界。'
  return ''
}
export function readFilters(query: LocationQuery): { filters: DiscoveryFilters; error: string } {
  const filters = defaultFilters()
  for (const key of Object.keys(filters) as (keyof DiscoveryFilters)[]) {
    const input = query[key]
    if (input === undefined) continue
    if (typeof input !== 'string') return { filters, error: '每个筛选条件只能填写一个值。' }
    if (key === 'page') filters.page = /^\d+$/.test(input) ? Number(input) : NaN
    else if (key === 'sort') filters.sort = input as DiscoveryFilters['sort']
    else filters[key] = input.trim()
  }
  return { filters, error: validateFilters(filters) }
}
export function filterQuery(filters: DiscoveryFilters): LocationQueryRaw {
  const query: LocationQueryRaw = {}
  for (const [key, value] of Object.entries(filters)) {
    if ((key === 'page' && value === 1) || (key === 'sort' && value === 'VERIFIED_DESC')) continue
    if (typeof value === 'string' && !value.trim()) continue
    query[key] = typeof value === 'string' ? value.trim() : String(value)
  }
  return query
}
