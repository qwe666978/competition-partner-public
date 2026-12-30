import type { Availability, EditableAvailability } from '../../user/matching-profile/types'

export interface TeamSchedule {
  timeZone: string | null
  availability: Availability[]
}
export interface ScheduleForm {
  timeZone: string
  availability: EditableAvailability[]
}
export interface ScheduleUpdate {
  expectedVersion: number
  timeZone: string
  availability: Availability[]
}
const dayMs = 86400000,
  firstDay = Date.parse('1000-01-01T00:00:00Z') / dayMs,
  lastDay = Date.parse('9999-12-31T00:00:00Z') / dayMs
function calendar(value: unknown, fallback: number): number | null {
  if (value === null) return fallback
  if (typeof value !== 'string' || !/^[1-9][0-9]{3}-[0-9]{2}-[0-9]{2}$/.test(value)) return null
  const date = new Date(value + 'T00:00:00Z')
  return Number.isFinite(date.getTime()) && date.toISOString().slice(0, 10) === value
    ? date.getTime() / dayMs
    : null
}
function occurs(from: number, to: number, weekday: number) {
  // Neutral UTC arithmetic for local calendar dates only, never a conversion of the declared time slots.
  const startDay = new Date(from * dayMs).getUTCDay() || 7
  return from + ((weekday - startDay + 7) % 7) <= to
}
export function validZone(value: unknown): value is string {
  if (
    typeof value !== 'string' ||
    !value ||
    value !== value.trim() ||
    value.length > 64 ||
    /^(?:[+-]|(?:GMT|UTC)[+-])/.test(value)
  )
    return false
  try {
    new Intl.DateTimeFormat('zh-CN', { timeZone: value })
    return true
  } catch {
    return false
  }
}
export function validateSchedule(form: ScheduleForm): string[] {
  if (!validZone(form.timeZone))
    return ['请明确填写有效的 IANA 时区，例如 Asia/Shanghai；不默认使用电脑时区。']
  if (!Array.isArray(form.availability) || form.availability.length > 28)
    return ['每周时段最多28条。']
  const dates: { from: number; to: number }[] = []
  for (let i = 0; i < form.availability.length; i++) {
    const s = form.availability[i]!
    if (
      !s ||
      !Number.isInteger(s.weekday) ||
      s.weekday < 1 ||
      s.weekday > 7 ||
      s.startMinute === null ||
      s.endMinute === null ||
      !Number.isInteger(s.startMinute) ||
      !Number.isInteger(s.endMinute) ||
      s.startMinute < 0 ||
      s.startMinute >= s.endMinute ||
      s.endMinute > 1440
    )
      return [`第${i + 1}段须填写有效星期和开始、结束时间；结束须晚于开始，跨日请拆分。`]
    const from = calendar(s.validFrom, firstDay),
      to = calendar(s.validTo, lastDay)
    if (from === null || to === null || from > to || !occurs(from, to, s.weekday))
      return [
        `第${i + 1}段有效日期须为1000～9999年的真实日期、开始不晚于结束，并实际包含所选星期。`,
      ]
    dates.push({ from, to })
  }
  for (let i = 0; i < form.availability.length; i++)
    for (let j = i + 1; j < form.availability.length; j++) {
      const a = form.availability[i]!,
        b = form.availability[j]!,
        from = Math.max(dates[i]!.from, dates[j]!.from),
        to = Math.min(dates[i]!.to, dates[j]!.to)
      if (
        a.weekday === b.weekday &&
        a.startMinute! < b.endMinute! &&
        b.startMinute! < a.endMinute! &&
        from <= to &&
        occurs(from, to, a.weekday)
      )
        return [`第${i + 1}段和第${j + 1}段在有效日期内重复或重叠，请调整后保存。`]
    }
  return []
}
export function isSchedule(value: unknown): value is TeamSchedule {
  if (!value || typeof value !== 'object') return false
  const v = value as TeamSchedule
  if (!Array.isArray(v.availability) || v.availability.length > 28) return false
  if (v.timeZone === null) return v.availability.length === 0
  if (
    v.availability.some(
      (s) =>
        !s ||
        typeof s !== 'object' ||
        typeof s.startMinute !== 'number' ||
        typeof s.endMinute !== 'number' ||
        !(s.validFrom === null || typeof s.validFrom === 'string') ||
        !(s.validTo === null || typeof s.validTo === 'string'),
    )
  )
    return false
  return validateSchedule({ timeZone: v.timeZone, availability: v.availability }).length === 0
}
export function canonicalSchedule<T extends TeamSchedule>(value: T): TeamSchedule {
  return {
    timeZone: value.timeZone,
    availability: value.availability
      .map((s) => ({
        weekday: s.weekday,
        startMinute: s.startMinute,
        endMinute: s.endMinute,
        validFrom: s.validFrom,
        validTo: s.validTo,
      }))
      .sort(
        (a, b) =>
          a.weekday - b.weekday ||
          a.startMinute - b.startMinute ||
          a.endMinute - b.endMinute ||
          (a.validFrom ?? '').localeCompare(b.validFrom ?? '') ||
          (a.validTo ?? '9999-12-32').localeCompare(b.validTo ?? '9999-12-32'),
      ),
  }
}
export function toForm(value: TeamSchedule): ScheduleForm {
  return { timeZone: value.timeZone ?? '', availability: canonicalSchedule(value).availability }
}
export function updateBody(expectedVersion: number, form: ScheduleForm): ScheduleUpdate {
  const errors = validateSchedule(form)
  if (errors.length) throw new Error(errors[0])
  const result = canonicalSchedule({
    timeZone: form.timeZone,
    availability: form.availability as Availability[],
  })
  return { expectedVersion, timeZone: form.timeZone, availability: result.availability }
}
export function copyUpdate(value: ScheduleUpdate): ScheduleUpdate {
  return {
    expectedVersion: value.expectedVersion,
    timeZone: value.timeZone,
    availability: value.availability.map((s) => ({ ...s })),
  }
}
export const weekdays = ['周一', '周二', '周三', '周四', '周五', '周六', '周日']
export const minuteLabel = (value: number) =>
  `${String(Math.floor(value / 60)).padStart(2, '0')}:${String(value % 60).padStart(2, '0')}`
