import { describe, it, expect } from 'vitest'
import { parsePage } from './api'
const item = () => ({
  userId: null,
  teamId: '1',
  positionCode: 'DEV',
  recruitmentVersion: 2,
  teamName: '合成队伍',
  positionTitle: '合成岗位',
  categoryCode: 'TECHNOLOGY',
  status: 'RANKED',
  score: 65,
  coverage: 0.65,
  parts: [{ feature: 'T', weight: 0.25, known: true, contribution: 25 }],
  reasons: ['共同时间适配'],
  missing: ['S'],
  confirmation: '合作适配',
  officialEligibility: '待本人及主办方确认',
  ruleVersion: 'rule-v1',
  policyVersion: 'collaboration-v1',
  evaluatedAt: '2026-12-19T01:00:00Z',
})
const page = () => ({
  items: [item()],
  nextCursor: null,
  hasMore: false,
  evaluatedAt: '2026-12-19T01:00:00Z',
  policyVersion: 'collaboration-v1',
  notice: '规则分不是成功率',
})
describe('recommendation response boundary', () => {
  it('only accepts a known broad empty reason on an empty page', () => {
    const empty = { ...page(), items: [], emptyReason: 'NO_PUBLIC_POSITIONS' }
    expect(parsePage(empty).emptyReason).toBe('NO_PUBLIC_POSITIONS')
    expect(parsePage({ ...empty, emptyReason: 'NO_AVAILABLE_MATCH' }).emptyReason).toBe(
      'NO_AVAILABLE_MATCH',
    )
    expect(parsePage({ ...empty, emptyReason: 'NO_VISIBLE_CANDIDATES' }).items).toEqual([])
    expect(() => parsePage({ ...empty, emptyReason: 'USER_BLOCKED' })).toThrow()
    expect(() => parsePage({ ...page(), emptyReason: 'NO_AVAILABLE_MATCH' })).toThrow()
  })
  it('accepts finite actual scores without raising low values', () => {
    const value = page()
    value.items[0]!.score = 0
    expect(parsePage(value).items[0]!.score).toBe(0)
  })
  it('rejects a score in the missing or unconfirmed area', () => {
    for (const status of ['INSUFFICIENT_PROFILE', 'NEEDS_CONFIRMATION']) {
      const value = page()
      value.items[0]!.status = status
      expect(() => parsePage(value)).toThrow()
    }
  })
  it('rejects ranked results below coverage threshold', () => {
    const value = page()
    value.items[0]!.coverage = 0.59
    expect(() => parsePage(value)).toThrow()
  })
  it('rejects invalid score ranges and nonfinite numbers', () => {
    for (const score of [NaN, Infinity, -1, 101]) {
      const value = page()
      value.items[0]!.score = score
      expect(() => parsePage(value)).toThrow()
    }
  })
  it('does not render esports through a generic recommendation card', () => {
    const value = page()
    value.items[0]!.categoryCode = 'ESPORTS'
    expect(() => parsePage(value)).toThrow()
  })
  it('rejects inconsistent continuation state', () => {
    const value = page()
    value.hasMore = true
    expect(() => parsePage(value)).toThrow()
  })
  it('accepts a missing-data result only without contributions', () => {
    const value = page() as unknown as Record<string, unknown>
    value.items = [
      {
        ...item(),
        status: 'INSUFFICIENT_PROFILE',
        score: null,
        coverage: 0.35,
        parts: [{ feature: 'T', weight: 0.25, known: false, contribution: null }],
        reasons: [],
      },
    ]
    expect(parsePage(value).items[0]!.score).toBeNull()
  })
})
