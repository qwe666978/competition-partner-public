export const modeLabels = {
  UNKNOWN: '未填写',
  ONLINE_ONLY: '仅接受线上',
  OFFLINE_ONLY: '仅接受线下',
  BOTH_ACCEPTED: '线上线下都接受',
}
export type PersonalMode = keyof typeof modeLabels
export const modeHelp: Record<PersonalMode, string> = {
  UNKNOWN: '尚未明确选择，不代表不限方式；不会从原有合作描述自动推断。',
  ONLINE_ONLY: '仅接受线上合作，线下要求仍需另外核对。',
  OFFLINE_ONLY: '仅接受线下合作，城市、场地和时间仍需另外核对。',
  BOTH_ACCEPTED: '也愿意配合线上线下两者都必须的岗位；不等于已经符合其他参赛或组队条件。',
}
export interface CooperationChoice {
  mode: PersonalMode
  useForMatching: boolean
  displaySummary: boolean
}
export interface CooperationPreference extends CooperationChoice {
  version: number
}
export interface CooperationUpdate extends CooperationChoice {
  expectedVersion: number
}
export const isMode = (v: unknown): v is PersonalMode =>
  typeof v === 'string' && Object.hasOwn(modeLabels, v)
export function isChoice(v: unknown): v is CooperationChoice {
  if (!v || typeof v !== 'object') return false
  const p = v as CooperationChoice
  return (
    isMode(p.mode) &&
    typeof p.useForMatching === 'boolean' &&
    typeof p.displaySummary === 'boolean' &&
    (!p.displaySummary || p.useForMatching)
  )
}
export function toChoice(p: CooperationChoice): CooperationChoice {
  return { mode: p.mode, useForMatching: p.useForMatching, displaySummary: p.displaySummary }
}
export function updateBody(version: number, choice: CooperationChoice): CooperationUpdate {
  if (
    !Number.isSafeInteger(version) ||
    version < 0 ||
    version >= Number.MAX_SAFE_INTEGER ||
    !isChoice(choice)
  )
    throw new Error('请核对合作方式、授权关系及服务器版本后保存。')
  return { expectedVersion: version, ...toChoice(choice) }
}
