import { ApiError, http } from '../../api/http'
import { dateValid, domains } from './model'

interface Overview {
  domains: { categoryCode: keyof typeof domains; amount: number }[]
  awards: number
  recentAwards: {
    experienceId: string
    name: string
    levelText: string
    awardedOn: string | null
  }[]
  published: { amount: number; publicId: string | null }
}

const id = (v: unknown) =>
  typeof v === 'string' && /^[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}$/.test(v)
const count = (v: number) => Number.isSafeInteger(v) && v >= 0

// Two requests can straddle an edit. Never replace an unavailable count with a plausible zero.
export async function readOverview(total: number) {
  if (!total) return null
  try {
    const {
      data: { data: v },
    } = await http.get<{ data: Overview }>('/me/experiences/overview')
    if (
      !v ||
      !Array.isArray(v.domains) ||
      !v.domains.every(
        (d) =>
          d &&
          typeof d.categoryCode === 'string' &&
          Object.hasOwn(domains, d.categoryCode) &&
          count(d.amount) &&
          d.amount > 0,
      ) ||
      new Set(v.domains.map((d) => d.categoryCode)).size !== v.domains.length ||
      v.domains.reduce((n, d) => n + d.amount, 0) !== total ||
      !count(v.awards) ||
      !Array.isArray(v.recentAwards) ||
      v.recentAwards.length !== Math.min(4, v.awards) ||
      !v.recentAwards.every(
        (a) =>
          a &&
          id(a.experienceId) &&
          typeof a.name === 'string' &&
          a.name.trim() &&
          typeof a.levelText === 'string' &&
          dateValid(a.awardedOn),
      ) ||
      !v.published ||
      !count(v.published.amount) ||
      v.published.amount > total ||
      (v.published.amount ? !id(v.published.publicId) : v.published.publicId !== null)
    )
      return null
    return v
  } catch (error) {
    if (error instanceof ApiError && [401, 403].includes(error.status)) throw error
    return null
  }
}
export type ResumeOverview = Overview
