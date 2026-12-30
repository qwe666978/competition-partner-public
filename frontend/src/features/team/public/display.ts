const modes: Record<string, string> = { ONLINE: '线上', OFFLINE: '线下', HYBRID: '线上与线下' }
export const cooperationLabel = (value: string) =>
  Object.hasOwn(modes, value) ? modes[value] : '方式待核对'
export function readRecruitmentPage(value: unknown): number | null {
  if (value === undefined) return 1
  if (typeof value !== 'string' || !/^[1-9]\d*$/.test(value)) return null
  const page = Number(value)
  return Number.isSafeInteger(page) && page <= 2147483647 ? page : null
}
