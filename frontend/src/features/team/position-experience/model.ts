export interface ExperienceRule {
  mode: 'UNKNOWN' | 'UNLIMITED' | 'EXPECTED'
  expectedCount: number | null
}
export const experienceLabels = {
  UNKNOWN: '未填写',
  UNLIMITED: '不限经验',
  EXPECTED: '期望同领域经历数',
}
export const experienceHelp = {
  UNKNOWN: '未填写不代表零次或不限，不从旧说明推断。',
  UNLIMITED: '明确不限经验，仍须核对其他条件。',
  EXPECTED: '填写1～20次，只供后续匹配软特征，不是申请或入队门槛。',
}
export interface PositionExperienceItem {
  positionId: string
  positionCode: string
  title: string
  experienceRequirement: ExperienceRule
}
export type PositionExperienceForm = PositionExperienceItem
export interface PositionExperienceUpdate {
  expectedVersion: number
  positions: { positionCode: string; experienceRequirement: ExperienceRule }[]
}
export function toForm(rows: PositionExperienceItem[]): PositionExperienceForm[] {
  return rows.map((p) => ({ ...p, experienceRequirement: { ...p.experienceRequirement } }))
}
export function validateForm(rows: PositionExperienceForm[]): string[] {
  if (
    !rows.length ||
    rows.length > 20 ||
    new Set(rows.map((r) => r.positionCode)).size !== rows.length ||
    rows.some((r) => !r || !/^[A-Za-z0-9_-]{1,40}$/.test(r.positionCode))
  )
    return ['请重新读取完整岗位清单。']
  return rows
    .filter((r) => !isExperienceRule(r.experienceRequirement))
    .map((r) => `${r.title}：请选择明确三态，期望次数须为1～20整数，另两态次数须为空。`)
}
export function updateBody(
  expectedVersion: number,
  rows: PositionExperienceForm[],
): PositionExperienceUpdate {
  if (
    validateForm(rows).length ||
    !Number.isSafeInteger(expectedVersion) ||
    expectedVersion < 1 ||
    expectedVersion >= Number.MAX_SAFE_INTEGER
  )
    throw new Error('请核对经验期望及服务器版本。')
  return {
    expectedVersion,
    positions: rows
      .map((p) => ({
        positionCode: p.positionCode,
        experienceRequirement: { ...p.experienceRequirement },
      }))
      .sort((a, b) => (a.positionCode < b.positionCode ? -1 : 1)),
  }
}
export function copyUpdate(body: PositionExperienceUpdate): PositionExperienceUpdate {
  return {
    expectedVersion: body.expectedVersion,
    positions: body.positions.map((p) => ({
      ...p,
      experienceRequirement: { ...p.experienceRequirement },
    })),
  }
}
export function isExperienceRule(value: unknown): value is ExperienceRule {
  if (!value || typeof value !== 'object' || Array.isArray(value)) return false
  const r = value as ExperienceRule
  return (
    Object.keys(r).sort().join(',') === 'expectedCount,mode' &&
    (r.mode === 'UNKNOWN' || r.mode === 'UNLIMITED'
      ? r.expectedCount === null
      : r.mode === 'EXPECTED' &&
        Number.isInteger(r.expectedCount) &&
        r.expectedCount !== null &&
        r.expectedCount >= 1 &&
        r.expectedCount <= 20)
  )
}
export function hasPositionExperience(positions: unknown): boolean {
  return (
    Array.isArray(positions) &&
    positions.length > 0 &&
    positions.length <= 20 &&
    positions.every((p) => p && isExperienceRule(p.experienceRequirement))
  )
}
