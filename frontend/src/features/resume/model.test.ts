import { it, expect } from 'vitest'
import { emptyInput, issues, normalized, validExperience } from './model'
import { item } from './testFixtures'
it('normalizes explicit minimal content and keeps unknown dates absent', () => {
  expect(normalized({ ...item, title: ' x ', startDate: '' })).toEqual({
    title: 'x',
    categoryCode: 'TECHNOLOGY',
    roleText: '',
    resultText: '',
    startDate: null,
    endDate: null,
  })
  expect(issues(emptyInput()).length).toBeGreaterThan(0)
})
it.each(['2026-02-30', '0999-01-01', '2026-01-01T12:00:00Z'])('rejects invalid date %s', (date) =>
  expect(issues({ ...item, startDate: date }).length).toBeGreaterThan(0),
)
it('rejects reversed dates and long text but accepts unicode codepoint boundary', () => {
  expect(issues({ ...item, startDate: '2026-02-02', endDate: '2026-02-01' }).length).toBe(1)
  expect(issues({ ...item, title: '竞'.repeat(101) }).length).toBe(1)
  expect(issues({ ...item, title: '😀'.repeat(100) })).toEqual([])
})
it.each([
  { visibility: 'PUBLIC' },
  { sourceType: 'VERIFIED' },
  { version: 0 },
  { startDate: undefined },
  { roleText: null },
])('rejects unsafe contract %j', (change) =>
  expect(validExperience({ ...item, ...change })).toBe(false),
)
it('accepts later current revisions but rejects unsafe numeric versions', () => {
  expect(validExperience({ ...item, version: 2 })).toBe(true)
  expect(validExperience({ ...item, version: Number.MAX_SAFE_INTEGER + 1 })).toBe(false)
})
