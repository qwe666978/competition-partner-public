import { it, expect } from 'vitest'
import { toForm, updateBody, copyUpdate, validateForm } from './model'
import { context } from './testFixtures'
it('mode changes clear the wire city list without mutating saved values', () => {
  const rows = toForm(context.draft.positions)
  rows[0]!.mode = 'ANY_CITY'
  rows[0]!.cityIds = ['2']
  const body = updateBody(1, rows)
  expect(body.positions[0]!.cityIds).toEqual([])
  expect(context.draft.positions[0]!.locationRequirement.mode).toBe('UNKNOWN')
  const copied = copyUpdate(body)
  copied.positions[0]!.cityIds.push('4')
  expect(body.positions[0]!.cityIds).toEqual([])
})
it('selected cities require 1 to 5 distinct available IDs', () => {
  const rows = toForm(context.draft.positions)
  rows[0]!.mode = 'SELECTED_CITIES'
  expect(validateForm(rows).length).toBe(1)
  rows[0]!.cityIds = ['2', '1']
  expect(updateBody(1, rows).positions[0]!.cityIds).toEqual(['1', '2'])
  rows[0]!.unavailableCityIds = ['1']
  expect(validateForm(rows)[0]).toContain('停用')
  rows[0]!.cityIds = ['2', '2']
  expect(validateForm(rows).length).toBe(1)
})
