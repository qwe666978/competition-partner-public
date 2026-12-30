import { expect, it } from 'vitest'
import {
  cooperationLabels,
  cooperationHelp,
  isCooperationMode,
  hasPositionCooperation,
  toForm,
  updateBody,
  copyUpdate,
  validateForm,
} from './model'
import { context } from './testFixtures'
it.each([undefined, null, 0, 1, true, {}, [], 'ONLINE', 'HYBRID', 'both_required', '__proto__'])(
  'rejects missing and unknown mode %j',
  (v) => expect(isCooperationMode(v)).toBe(false),
)
it.each(Object.keys(cooperationLabels))('accepts exact confirmed mode %s', (v) =>
  expect(isCooperationMode(v)).toBe(true),
)
it('both and either explain distinct requirements without inferring member consent', () => {
  expect(cooperationHelp.BOTH_REQUIRED).toContain('两种合作都需要')
  expect(cooperationHelp.EITHER).toContain('任选一种')
  expect(cooperationHelp.UNKNOWN).toContain('不会从旧的合作描述自动推断')
})
it.each([
  [],
  null,
  [{}],
  [{ cooperationRequirement: undefined }],
  Array(21).fill({ cooperationRequirement: 'UNKNOWN' }),
])('invalid snapshot list cannot become unknown %j', (v) =>
  expect(hasPositionCooperation(v)).toBe(false),
)
it('explicit unknown is valid and copy is independent', () => {
  expect(hasPositionCooperation(context.draft.positions)).toBe(true)
  const rows = toForm(context.draft.positions)
  rows[0]!.cooperationRequirement = 'BOTH_REQUIRED'
  expect(context.draft.positions[0]!.cooperationRequirement).toBe('UNKNOWN')
  const body = updateBody(1, rows),
    copy = copyUpdate(body)
  body.positions[0]!.cooperationRequirement = 'EITHER'
  expect(copy.positions[0]!.cooperationRequirement).toBe('BOTH_REQUIRED')
  expect(Object.keys(copy.positions[0]!)).toEqual(['positionCode', 'cooperationRequirement'])
})
it('canonical order is case sensitive; invalid versions, lists or fields cannot be saved', () => {
  const row = context.draft.positions[0]!
  const a = { ...row, positionCode: 'a' },
    z = { ...row, positionId: '42', positionCode: 'Z' }
  expect(updateBody(1, [a, z])).toEqual(updateBody(1, [z, a]))
  for (const v of [0, 1.2, NaN, Number.MAX_SAFE_INTEGER + 1])
    expect(() => updateBody(v, [row])).toThrow()
  for (const rows of [
    [],
    [row, row],
    [{ ...row, positionCode: '坏' }],
    [{ ...row, cooperationRequirement: 'HYBRID' as never }],
  ]) {
    expect(validateForm(rows).length).toBeGreaterThan(0)
    expect(() => updateBody(1, rows)).toThrow()
  }
})
