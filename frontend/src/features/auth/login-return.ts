import type { LocationQuery, LocationQueryRaw } from 'vue-router'
import { esportsEnabled } from '../release/features'
import { categories, sorts } from '../matching/recommendations/api'
import { allowedArea } from '../matching/setup/links'
import { isId } from '../../api/id'

// 只带回常用入口和公开赛事筛选，不转发外部 URL、私有对象编号或上一个账号的游标。
const destinations = new Set([
  '/account/experiences',
  '/account/reviews',
  '/account/resume-publication',
  '/account/team-memberships',
  '/account/teams',
  '/account/competition-favorites',
  '/account/competition-drafts',
  '/account/matching-profile',
  '/account/matching-setup',
  '/account/recommendations',
  '/notifications',
])

export function loginQuery(path: unknown, query: LocationQuery = {}): LocationQueryRaw {
  if (typeof path !== 'string') return {}
  if (
    !destinations.has(path) &&
    !(/^\/competitions\/[0-9]+$/.test(path) && isId(path.split('/')[2]))
  )
    return {}
  const result: LocationQueryRaw = { next: path }
  if (path === '/account/matching-setup' && query.area) result.area = allowedArea(query.area)
  if (path === '/account/recommendations') {
    if (isId(query.scopeId)) result.scopeId = query.scopeId
    if (
      typeof query.categoryCode === 'string' &&
      Object.hasOwn(categories, query.categoryCode) &&
      (esportsEnabled.value || query.categoryCode !== 'ESPORTS')
    )
      result.categoryCode = query.categoryCode
    if (typeof query.sort === 'string' && Object.hasOwn(sorts, query.sort)) result.sort = query.sort
  }
  return result
}

export function afterLogin(query: LocationQuery) {
  const { next, ...filters } = loginQuery(query.next, query)
  return typeof next === 'string' ? { path: next, query: filters } : { path: '/account' }
}
