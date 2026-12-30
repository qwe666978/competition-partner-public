import { expect, it } from 'vitest'
import {
  canonicalSchedule,
  copyUpdate,
  isSchedule,
  minuteLabel,
  toForm,
  updateBody,
  validateSchedule,
  validZone,
} from './model'
import { slot } from './testFixtures'
it('preserves unknown empty and never invents a timezone', () => {
  expect(isSchedule({ timeZone: null, availability: [] })).toBe(true)
  expect(toForm({ timeZone: null, availability: [] })).toEqual({ timeZone: '', availability: [] })
  expect(validateSchedule({ timeZone: 'Asia/Shanghai', availability: [] })).toEqual([])
})
it.each(['+08:00', 'GMT+08:00', ' Asia/Shanghai', 'Fake/Zone', ''])(
  'rejects offset or unknown timezone %s',
  (zone) => expect(validZone(zone)).toBe(false),
)
it.each(['Asia/Shanghai', 'America/New_York', 'UTC'])('accepts explicit timezone %s', (zone) =>
  expect(validZone(zone)).toBe(true),
)
it.each([
  { ...slot, weekday: 0 },
  { ...slot, weekday: 8 },
  { ...slot, startMinute: null },
  { ...slot, startMinute: -1 },
  { ...slot, startMinute: 1.5 },
  { ...slot, endMinute: 1140 },
  { ...slot, endMinute: 1441 },
  { ...slot, startMinute: 1380, endMinute: 60 },
  { ...slot, validFrom: '2026-02-30' },
  { ...slot, validFrom: '0999-01-01' },
  { ...slot, validFrom: '2026-11-17', validTo: '2026-11-16' },
  { ...slot, validFrom: '2026-11-17', validTo: '2026-11-17' },
])('rejects invalid local slot %j', (s) =>
  expect(validateSchedule({ timeZone: 'Asia/Shanghai', availability: [s] })).not.toEqual([]),
)
it('accepts inclusive endpoints, midnight split and adjacent intervals', () => {
  expect(
    validateSchedule({
      timeZone: 'Asia/Shanghai',
      availability: [
        { ...slot, startMinute: 0, endMinute: 60, validFrom: '2026-11-16', validTo: '2026-11-16' },
        { ...slot, startMinute: 60, endMinute: 120 },
      ],
    }),
  ).toEqual([])
  expect(
    validateSchedule({
      timeZone: 'Asia/Shanghai',
      availability: [
        { ...slot, weekday: 7, startMinute: 1380, endMinute: 1440 },
        { ...slot, startMinute: 0, endMinute: 60 },
      ],
    }),
  ).toEqual([])
  expect(minuteLabel(1440)).toBe('24:00')
})
it('rejects real recurring overlap but permits disjoint validity ranges', () => {
  expect(validateSchedule({ timeZone: 'Asia/Shanghai', availability: [slot, slot] })[0]).toContain(
    '重复或重叠',
  )
  expect(
    validateSchedule({
      timeZone: 'Asia/Shanghai',
      availability: [
        { ...slot, validFrom: '2026-11-16', validTo: '2026-11-23' },
        { ...slot, validFrom: '2026-11-23', validTo: '2026-11-30' },
      ],
    }),
  ).not.toEqual([])
  expect(
    validateSchedule({
      timeZone: 'Asia/Shanghai',
      availability: [
        { ...slot, validFrom: '2026-11-16', validTo: '2026-11-16' },
        { ...slot, validFrom: '2026-11-23', validTo: '2026-11-23' },
      ],
    }),
  ).toEqual([])
})
it('calendar range intersection without a shared weekday is not overlap', () => {
  expect(
    validateSchedule({
      timeZone: 'Asia/Shanghai',
      availability: [
        { ...slot, validFrom: '2026-11-16', validTo: '2026-11-22' },
        { ...slot, validFrom: '2026-11-17', validTo: '2026-11-23' },
      ],
    }),
  ).toEqual([])
})
it('stores DST wall clock intentions without claiming a computed intersection', () => {
  const schedule = {
    timeZone: 'America/New_York',
    availability: [
      {
        ...slot,
        weekday: 7,
        startMinute: 120,
        endMinute: 180,
        validFrom: '2027-03-14',
        validTo: '2027-03-14',
      },
    ],
  }
  expect(isSchedule(schedule)).toBe(true)
  expect(canonicalSchedule(schedule)).toEqual(schedule)
})
it('whitelists fields, canonicalizes order without mutation and freezes an independent retry copy', () => {
  const original = {
    timeZone: 'Asia/Shanghai',
    availability: [{ ...slot, weekday: 7, secret: 'not permitted' }, slot],
  }
  const body = updateBody(4, original)
  expect(body.availability[0]!.weekday).toBe(1)
  expect(original.availability[0]!.weekday).toBe(7)
  expect(body.availability[1]).not.toHaveProperty('secret')
  const saved = copyUpdate(body)
  body.availability[0]!.endMinute = 1380
  expect(saved.availability[0]!.endMinute).toBe(1260)
})
it.each([
  undefined,
  null,
  {},
  { timeZone: null, availability: [slot] },
  { timeZone: 'Asia/Shanghai', availability: [{ ...slot, validFrom: undefined }] },
  { timeZone: 'Asia/Shanghai', availability: [slot, slot] },
  { timeZone: 'Asia/Shanghai', availability: Array(29).fill(slot) },
])('malformed snapshot %j never becomes unknown silently', (value) =>
  expect(isSchedule(value)).toBe(false),
)
it('rejects oversized form and does not produce a payload from incomplete input', () => {
  expect(
    validateSchedule({ timeZone: 'Asia/Shanghai', availability: Array(29).fill(slot) }),
  ).not.toEqual([])
  expect(() => updateBody(1, { timeZone: '', availability: [] })).toThrow()
})
