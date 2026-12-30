import { expect, it } from 'vitest'
import { context } from './testFixtures'
import {
  isRequirement,
  hasPositionTime,
  toForm,
  validateForm,
  updateBody,
  copyUpdate,
} from './model'
it.each([
  { syncMode: ['UNKNOWN'], weeklyHours: null, hardMinimum: false },
  null,
  undefined,
  {},
  { syncMode: 'BAD', weeklyHours: null, hardMinimum: false },
  { syncMode: 'UNKNOWN', hardMinimum: false },
  { syncMode: 'REQUIRED', weeklyHours: '2', hardMinimum: false },
  { syncMode: 'REQUIRED', weeklyHours: NaN, hardMinimum: false },
  { syncMode: 'REQUIRED', weeklyHours: Infinity, hardMinimum: false },
])('invalid response is never unknown: %j', (value) => expect(isRequirement(value)).toBe(false))
it.each([0, 0.1, 1.01, 168.25, -1])('rejects non-quarter/range %s', (weeklyHours) =>
  expect(isRequirement({ syncMode: 'REQUIRED', weeklyHours, hardMinimum: false })).toBe(false),
)
it.each([0.25, 2.5, 168])('allows bounded quarters %s', (weeklyHours) =>
  expect(isRequirement({ syncMode: 'REQUIRED', weeklyHours, hardMinimum: true })).toBe(true),
)
it('three states remain distinct and no-sync implies no score or asynchronous consent', () => {
  for (const syncMode of ['UNKNOWN', 'REQUIRED', 'NOT_REQUIRED'])
    expect(isRequirement({ syncMode, weeklyHours: null, hardMinimum: false })).toBe(true)
  for (const syncMode of ['UNKNOWN', 'NOT_REQUIRED']) {
    expect(isRequirement({ syncMode, weeklyHours: 1, hardMinimum: false })).toBe(false)
    expect(isRequirement({ syncMode, weeklyHours: null, hardMinimum: true })).toBe(false)
  }
  expect(isRequirement({ syncMode: 'REQUIRED', weeklyHours: null, hardMinimum: true })).toBe(false)
  expect(hasPositionTime([])).toBe(false)
  expect(hasPositionTime([{ timeRequirement: undefined }])).toBe(false)
})
it.each(['0', '0.1', '2.000', '2e0', '2,5', 'NaN', 'Infinity', '-1', '169'])(
  'preserves and rejects invalid hours text %s',
  (value) => {
    const form = toForm(context.draft.positions)
    form[0]!.syncMode = 'REQUIRED'
    form[0]!.weeklyHours = value
    expect(validateForm(form)).toHaveLength(1)
    expect(() => updateBody(1, form)).toThrow()
  },
)
it('blank is null, not zero; changing mode does not erase other values', () => {
  const form = toForm(context.draft.positions)
  expect(form[0]!.weeklyHours).toBe('')
  form[0]!.syncMode = 'REQUIRED'
  form[0]!.hardMinimum = true
  expect(validateForm(form)).toHaveLength(1)
  form[0]!.weeklyHours = '2.50'
  expect(validateForm(form)).toEqual([])
  form[0]!.syncMode = 'NOT_REQUIRED'
  expect(validateForm(form)).toHaveLength(1)
  expect(form[0]!.weeklyHours).toBe('2.50')
})
it('canonical complete update strips titles and IDs, sorts codes, freezes replay body', () => {
  const form = toForm(context.draft.positions)
  form[0]!.syncMode = 'REQUIRED'
  form[0]!.weeklyHours = '2.50'
  form.push({ ...form[0]!, positionId: '42', positionCode: 'ABC' })
  const body = updateBody(7, form),
    copy = copyUpdate(body)
  form[0]!.weeklyHours = '9'
  body.positions[0]!.timeRequirement.weeklyHours = 10
  expect(copy.positions.map((p) => p.positionCode)).toEqual(['ABC', 'DEV'])
  expect(copy.positions[0]!.timeRequirement.weeklyHours).toBe(2.5)
  expect(copy.positions[0]).not.toHaveProperty('title')
  expect(copy.positions[0]).not.toHaveProperty('positionId')
})
