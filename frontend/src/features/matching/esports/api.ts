import { http } from '../../../api/http'

export interface Option {
  id: string
  code: string
  name: string
  enabled: boolean
  version: number
  tiers: string[]
}
export interface Catalog {
  gameId: string
  gameName: string
  enabled: boolean
  roles: Option[]
  seasons: Option[]
}
export type Mode = 'UNKNOWN' | 'ANY' | 'SELECTED'
export interface Profile {
  context: {
    gameId: string
    game: string
    platform: string
    regionId: string
    region: string
    selectable: boolean
  }
  version: number
  roleMode: Mode
  roles: { id: string; name: string; enabled: boolean }[]
  seasonId: string | null
  season: string | null
  tier: number | null
  tierName: string | null
  current: boolean
}
export interface Requirement {
  roleMode: Mode
  roleId: string | null
  role: string | null
  requiredRole: boolean
  seasonId: string | null
  season: string | null
  minTier: number | null
  maxTier: number | null
  targetTier: number | null
  tiers: string[]
}
export interface Draft {
  teamId: string
  teamVersion: number
  reviewStatus: string
  lifecycle: string
  gameId: string | null
  regionName: string | null
  available: boolean
  jobs: { code: string; title: string; requirement: Requirement | null }[]
}
export const sources = {
  GAME: ['游戏意愿', '/account/game-matching'],
  PLATFORM: ['平台意愿', '/account/game-platform-matching'],
  REGION: ['区服意愿', '/account/game-region-matching'],
  ROLE: ['游戏位置', ''],
  RANK: ['赛季段位', ''],
  TIME: ['训练时间', '/account/matching-consent'],
  GOAL: ['合作目标', '/account/matching-consent'],
  COMMUNICATION: ['沟通与合作偏好', '/account/matching-consent'],
} as const
export type Key = keyof typeof sources
export const keys = Object.keys(sources) as Key[]
export interface Permissions {
  version: number
  fields: Record<
    Key,
    { sourceVersion: number; canUse: boolean; canShare: boolean; use: boolean; share: boolean }
  >
}
export const getData = async <T>(path: string) => (await http.get<{ data: T }>(path)).data.data
export function catalogPath(game: string, admin = false) {
  if (!/^[1-9][0-9]{0,18}$/.test(game)) throw new Error('游戏编号无效')
  return (admin ? '/admin' : '') + '/matching-games/' + game + '/competition-options'
}
export function describe(rule: Requirement) {
  const role =
    rule.roleMode === 'ANY'
      ? '位置不限'
      : rule.roleMode === 'SELECTED'
        ? (rule.requiredRole ? '必须担任' : '优先考虑') + rule.role
        : '位置待确认'
  if (!rule.seasonId || !rule.minTier || !rule.maxTier) return role + ' · 赛季段位待确认'
  const range = rule.tiers[rule.minTier - 1] + ' 至 ' + rule.tiers[rule.maxTier - 1]
  return [
    role,
    rule.season,
    range,
    rule.targetTier ? '目标 ' + rule.tiers[rule.targetTier - 1] : '',
  ]
    .filter(Boolean)
    .join(' · ')
}
