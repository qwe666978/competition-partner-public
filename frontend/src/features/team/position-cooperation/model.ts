export type CooperationMode =
  'UNKNOWN' | 'ONLINE_ONLY' | 'OFFLINE_ONLY' | 'BOTH_REQUIRED' | 'EITHER'
export const cooperationLabels: Record<CooperationMode, string> = {
  UNKNOWN: '未填写',
  ONLINE_ONLY: '必须线上',
  OFFLINE_ONLY: '必须线下',
  BOTH_REQUIRED: '线上线下两者都必须',
  EITHER: '线上或线下均可（满足任一即可）',
}
export const cooperationHelp: Record<CooperationMode, string> = {
  UNKNOWN: '尚未声明要求，不代表不限方式或已满足条件；不会从旧的合作描述自动推断。',
  ONLINE_ONLY: '该岗位要求线上合作。此处不代替个人意愿或参赛资格确认。',
  OFFLINE_ONLY: '该岗位要求线下合作。城市、场地及可达范围仍须另外核对。',
  BOTH_REQUIRED: '线上与线下两种合作都需要；只接受其中一种不表示满足要求。',
  EITHER: '线上、线下任选一种即可，接受其中一种就符合这项方式要求；其他条件仍须核对。',
}
export interface PositionCooperationItem {
  positionId: string
  positionCode: string
  title: string
  cooperationRequirement: CooperationMode
}
export type PositionCooperationForm = PositionCooperationItem
export interface PositionCooperationUpdate {
  expectedVersion: number
  positions: { positionCode: string; cooperationRequirement: CooperationMode }[]
}
export function isCooperationMode(value: unknown): value is CooperationMode {
  return typeof value === 'string' && Object.hasOwn(cooperationLabels, value)
}
export function hasPositionCooperation(positions: unknown): boolean {
  return (
    Array.isArray(positions) &&
    positions.length > 0 &&
    positions.length <= 20 &&
    positions.every((p) => p && isCooperationMode(p.cooperationRequirement))
  )
}
export function toForm(positions: PositionCooperationItem[]): PositionCooperationForm[] {
  return positions.map((p) => ({ ...p }))
}
export function validateForm(rows: PositionCooperationForm[]): string[] {
  if (!rows.length || rows.length > 20) return ['请先在招募正文中配置启用岗位，再重新读取。']
  if (
    new Set(rows.map((p) => p.positionCode)).size !== rows.length ||
    rows.some((p) => !/^[A-Za-z0-9_-]{1,40}$/.test(p.positionCode))
  )
    return ['岗位清单无法核对，请重新读取。']
  return rows
    .filter((p) => !isCooperationMode(p.cooperationRequirement))
    .map((p) => `${p.title}：请选择明确的合作方式，未知值不能按未填写处理。`)
}
export function updateBody(
  expectedVersion: number,
  rows: PositionCooperationForm[],
): PositionCooperationUpdate {
  const issues = validateForm(rows)
  if (issues.length || !Number.isSafeInteger(expectedVersion) || expectedVersion < 1)
    throw new Error(issues[0] ?? '请重新读取团队版本。')
  return {
    expectedVersion,
    positions: rows
      .map((p) => ({
        positionCode: p.positionCode,
        cooperationRequirement: p.cooperationRequirement,
      }))
      .sort((a, b) =>
        a.positionCode < b.positionCode ? -1 : a.positionCode > b.positionCode ? 1 : 0,
      ),
  }
}
export function copyUpdate(body: PositionCooperationUpdate): PositionCooperationUpdate {
  return { expectedVersion: body.expectedVersion, positions: body.positions.map((p) => ({ ...p })) }
}
