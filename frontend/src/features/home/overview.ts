import { http } from '../../api/http'
import { isId } from '../../api/id'
import { discoveryApi } from '../competition/discovery/api'
import { defaultFilters } from '../competition/discovery/search'
import type { PublicItem } from '../competition/discovery/types'
import { esportsEnabled } from '../release/features'

export interface Activity {
  scopeId: string
  title: string
  scopeName: string | null
  categoryCode: string
  teamCount: number
}

export interface TeamSummary {
  managedTeams: number
  pendingApplications: number
  receivedPendingInvitations: number
}

export async function readActivity(): Promise<Activity[]> {
  const { data } = (await http.get<{ data: Activity[] }>('/teams/active-competitions')).data
  if (
    !Array.isArray(data) ||
    data.length > 3 ||
    data.some(
      (v) =>
        !isId(v.scopeId) ||
        typeof v.title !== 'string' ||
        !Number.isSafeInteger(v.teamCount) ||
        v.teamCount < 1,
    )
  )
    throw new Error('无法核对招募情况')
  return data.filter((row) => row.categoryCode !== 'ESPORTS' || esportsEnabled.value)
}

export async function readSummary(): Promise<TeamSummary> {
  const { data } = (await http.get<{ data: TeamSummary }>('/me/team-summary')).data
  if (
    ![data.managedTeams, data.pendingApplications, data.receivedPendingInvitations].every(
      (v) => Number.isSafeInteger(v) && v >= 0,
    )
  )
    throw new Error('无法核对组队数量')
  return data
}

export interface Calendar {
  latest?: PublicItem
  upcoming: PublicItem[]
  asOf: string
  unavailable?: boolean
}

const visible = (item: PublicItem) => item.categoryCode !== 'ESPORTS' || esportsEnabled.value
export async function readCalendar(): Promise<Calendar> {
  const recent = await discoveryApi.list(defaultFilters(), 1)
  const latest = recent.items.find(visible)
  const asOf = recent.evaluatedAt
  if (!recent.items.length || !Number.isFinite(Date.parse(asOf)))
    return { latest, upcoming: [], asOf }
  try {
    // Server time also drives the registration status. An absent opening
    // time does not prevent showing a known future deadline.
    const deadlines = await discoveryApi.list(
      { ...defaultFilters(), sort: 'DEADLINE_ASC', closesFrom: asOf },
      20,
    )
    const upcoming = deadlines.items
      .filter(
        (item) =>
          visible(item) &&
          !['SUSPENDED', 'CLOSED'].includes(item.registrationStatus) &&
          !['CANCELLED', 'ENDED'].includes(item.eventProgress ?? '') &&
          Date.parse(item.registrationClosesAt ?? '') > Date.parse(deadlines.evaluatedAt),
      )
      .slice(0, 3)
    return { latest, upcoming, asOf: deadlines.evaluatedAt }
  } catch {
    return { latest, upcoming: [], asOf, unavailable: true }
  }
}

const beijing = new Intl.DateTimeFormat('zh-CN', {
  timeZone: 'Asia/Shanghai',
  month: 'numeric',
  day: 'numeric',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
})
export function deadlineText(item: PublicItem) {
  const value = Date.parse(item.registrationClosesAt ?? '')
  return Number.isFinite(value) ? beijing.format(value) : ''
}
