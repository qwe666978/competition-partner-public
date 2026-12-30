// The controls use Beijing time, even on a computer running in another zone.
// Keep original ISO values (including offsets and microseconds) until edited.
const dayMs = 86_400_000
const beijingOffset = 8 * 3_600_000

function wallTime(ms: number) {
  return new Date(ms + beijingOffset).toISOString().slice(0, 19)
}

// MySQL 和接口精确到微秒，Date.parse 只保留毫秒。相差一微秒的两端仍能构成有效范围。
export function deadlineMicros(iso: string): bigint | null {
  const match =
    /^(\d{4}-\d{2}-\d{2})T([01]\d|2[0-3]):[0-5]\d:[0-5]\d(?:\.(\d{1,6}))?(?:Z|[+-](?:(?:0\d|1[0-7]):[0-5]\d|18:00))$/.exec(
      iso,
    )
  if (!match) return null
  const ms = Date.parse(iso)
  const day = Date.parse(match[1] + 'T00:00:00Z')
  if (
    !Number.isFinite(day) ||
    !Number.isFinite(ms) ||
    new Date(day).toISOString().slice(0, 10) !== match[1] ||
    ms < Date.parse('1000-01-01T00:00:00Z') ||
    ms > Date.parse('9999-12-31T23:59:59.999Z')
  )
    return null
  return BigInt(ms) * 1000n + BigInt((match[3] ?? '').padEnd(6, '0').slice(3))
}

export function preciseBound(iso: string) {
  const us = deadlineMicros(iso)
  return us !== null && (us + BigInt(beijingOffset) * 1000n) % (BigInt(dayMs) * 1000n) !== 0n
}

export function calendarValue(iso: string, upper: boolean, precise: boolean) {
  const ms = Date.parse(iso)
  if (deadlineMicros(iso) === null) return ''
  if (precise) return wallTime(ms)
  // The UI includes the last day. The API excludes midnight on the following day.
  return wallTime(upper && !preciseBound(iso) ? ms - 1 : ms).slice(0, 10)
}

export function boundValue(value: string, upper: boolean, precise: boolean) {
  if (!value) return ''
  if (precise) return value + (value.length === 16 ? ':00' : '') + '+08:00'
  const start = Date.parse(value + 'T00:00:00+08:00')
  if (!Number.isFinite(start)) return value
  // 北京时间 10000 年的零点仍在 UTC 9999 年内。
  if (upper && value === '9999-12-31') return '9999-12-31T16:00:00Z'
  return wallTime(start + (upper ? dayMs : 0)) + '+08:00'
}

export function nextDays(days: 7 | 30, now = Date.now()) {
  const start = Math.ceil(now / 1000) * 1000
  return [wallTime(start) + '+08:00', wallTime(start + days * dayMs) + '+08:00'] as const
}
