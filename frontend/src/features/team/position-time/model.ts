export type SyncMode = 'UNKNOWN' | 'REQUIRED' | 'NOT_REQUIRED'
export interface TimeRequirement {
  syncMode: SyncMode
  weeklyHours: number | null
  hardMinimum: boolean
}
export interface PositionTimeItem {
  positionId: string
  positionCode: string
  title: string
  timeRequirement: TimeRequirement
}
export interface PositionTimeForm extends Omit<PositionTimeItem, 'timeRequirement'> {
  syncMode: SyncMode
  weeklyHours: string
  hardMinimum: boolean
}
export interface PositionTimeUpdate {
  expectedVersion: number
  positions: { positionCode: string; timeRequirement: TimeRequirement }[]
}
export const syncLabels = { UNKNOWN: '未填写', REQUIRED: '需要同步', NOT_REQUIRED: '不要求同步' }
export function isRequirement(value: unknown): value is TimeRequirement {
  if (!value || typeof value !== 'object') return false
  const r = value as TimeRequirement
  if (
    typeof r.syncMode !== 'string' ||
    !Object.hasOwn(syncLabels, r.syncMode) ||
    typeof r.hardMinimum !== 'boolean'
  )
    return false
  if (r.syncMode !== 'REQUIRED') return r.weeklyHours === null && !r.hardMinimum
  return r.weeklyHours === null
    ? !r.hardMinimum
    : typeof r.weeklyHours === 'number' &&
        Number.isFinite(r.weeklyHours) &&
        r.weeklyHours >= 0.25 &&
        r.weeklyHours <= 168 &&
        Number.isInteger(r.weeklyHours * 4)
}
export function hasPositionTime(positions: unknown): boolean {
  return (
    Array.isArray(positions) &&
    positions.length > 0 &&
    positions.length <= 20 &&
    positions.every((p) => p && isRequirement(p.timeRequirement))
  )
}
export function toForm(positions: PositionTimeItem[]): PositionTimeForm[] {
  return positions.map(({ positionId, positionCode, title, timeRequirement: r }) => ({
    positionId,
    positionCode,
    title,
    syncMode: r.syncMode,
    weeklyHours: r.weeklyHours === null ? '' : String(r.weeklyHours),
    hardMinimum: r.hardMinimum,
  }))
}
export function validateForm(rows: PositionTimeForm[]): string[] {
  if (!rows.length || rows.length > 20) return ['请先在招募正文中配置启用岗位，再重新读取。']
  const errors: string[] = []
  for (const row of rows) {
    const raw = row.weeklyHours.trim()
    const hours = raw === '' ? null : Number(raw)
    if (
      (raw && !/^(?:\d+(?:\.\d{1,2})?|\.\d{1,2})$/.test(raw)) ||
      !isRequirement({ syncMode: row.syncMode, weeklyHours: hours, hardMinimum: row.hardMinimum })
    )
      errors.push(
        `${row.title}：需要同步时小时须为0.25～168、以0.25递增；硬下限须填小时。未填写或不要求同步时，请明确清空小时并取消硬下限。`,
      )
  }
  return errors
}
export function updateBody(expectedVersion: number, rows: PositionTimeForm[]): PositionTimeUpdate {
  const errors = validateForm(rows)
  if (errors.length) throw new Error(errors[0])
  return {
    expectedVersion,
    positions: rows
      .map((r) => ({
        positionCode: r.positionCode,
        timeRequirement: {
          syncMode: r.syncMode,
          weeklyHours: r.weeklyHours.trim() === '' ? null : Number(r.weeklyHours),
          hardMinimum: r.hardMinimum,
        },
      }))
      .sort((a, b) =>
        a.positionCode < b.positionCode ? -1 : a.positionCode > b.positionCode ? 1 : 0,
      ),
  }
}
export function copyUpdate(body: PositionTimeUpdate): PositionTimeUpdate {
  return {
    expectedVersion: body.expectedVersion,
    positions: body.positions.map((p) => ({
      positionCode: p.positionCode,
      timeRequirement: { ...p.timeRequirement },
    })),
  }
}
