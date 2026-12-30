import { it, expect } from 'vitest'
import { toForm, updateBody, copyUpdate, validateForm } from './model'
import { context } from './testFixtures'
it('copies nested rules and only writes explicit input fields', () => {
  const rows = toForm(context.draft.positions)
  rows[0]!.experienceRequirement = { mode: 'EXPECTED', expectedCount: 2 }
  expect(context.draft.positions[0]!.experienceRequirement.mode).toBe('UNKNOWN')
  const body = updateBody(1, rows)
  const copied = copyUpdate(body)
  copied.positions[0]!.experienceRequirement.expectedCount = 4
  expect(body.positions[0]!.experienceRequirement.expectedCount).toBe(2)
  expect(Object.keys(body.positions[0]!)).toEqual(['positionCode', 'experienceRequirement'])
})
it('missing, duplicate and inconsistent rules cannot save', () => {
  const rows = toForm(context.draft.positions)
  expect(validateForm([]).length).toBe(1)
  expect(validateForm([...rows, ...rows]).length).toBe(1)
  rows[0]!.experienceRequirement = { mode: 'UNLIMITED', expectedCount: 3 }
  expect(() => updateBody(1, rows)).toThrow()
  expect(() => updateBody(Number.MAX_SAFE_INTEGER, toForm(context.draft.positions))).toThrow()
})
