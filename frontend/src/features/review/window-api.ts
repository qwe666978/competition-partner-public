import { ApiError, http } from '../../api/http'
export interface WindowDates {
  policyVersion: 'P10_V1'
  terminationAt: string | null
  opensAt: string | null
  closesAt: string | null
}
export interface WindowView extends WindowDates {
  state: 'NOT_PREPARED' | 'COOLING_OFF' | 'WINDOW_OPEN' | 'WINDOW_EXPIRED'
}
export interface PreparationCheck {
  state:
    | 'READY_TO_PREPARE'
    | 'INSUFFICIENT_OVERLAP'
    | 'COOPERATION_NOT_ENDED'
    | 'SOURCE_UNAVAILABLE'
    | 'ALREADY_PREPARED'
  policyVersion: 'P10_V1'
}
const invalid = () =>
  new ApiError(502, {
    code: 'WINDOW_CONTRACT_INVALID',
    message: '合作窗口或回执无法完整核对，请重新读取。',
  })
export function validWindowId(value: string) {
  return /^[1-9][0-9]{0,18}$/.test(value) && BigInt(value) <= 9223372036854775807n
}
function base(team: string, target: string) {
  if (!validWindowId(team) || !validWindowId(target))
    throw new ApiError(400, { code: 'INVALID_REQUEST', message: '合作窗口链接不正确。' })
  return `/me/teams/${team}/cooperation-windows/${target}`
}
function instant(value: unknown): bigint {
  if (typeof value !== 'string' || !/^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(?:\.\d{1,9})?Z$/.test(value))
    throw invalid()
  const ms = Date.parse(value)
  if (!Number.isFinite(ms) || new Date(ms).toISOString().slice(0, 19) !== value.slice(0, 19))
    throw invalid()
  const fraction = value.match(/\.(\d+)Z$/)?.[1] ?? ''
  return BigInt(Math.floor(ms / 1000)) * 1000000000n + BigInt(fraction.padEnd(9, '0'))
}
function dates(value: unknown, empty: boolean): WindowDates {
  const v = value as WindowDates | null
  if (!v || v.policyVersion !== 'P10_V1') throw invalid()
  if (empty) {
    if (v.terminationAt !== null || v.opensAt !== null || v.closesAt !== null) throw invalid()
  } else {
    const end = instant(v.terminationAt)
    if (
      instant(v.opensAt) - end !== 172800000000000n ||
      instant(v.closesAt) - end !== 2592000000000000n
    )
      throw invalid()
  }
  return {
    policyVersion: 'P10_V1',
    terminationAt: v.terminationAt,
    opensAt: v.opensAt,
    closesAt: v.closesAt,
  }
}
export function projectWindow(value: unknown): WindowView {
  const v = value as WindowView | null
  if (!v || !['NOT_PREPARED', 'COOLING_OFF', 'WINDOW_OPEN', 'WINDOW_EXPIRED'].includes(v.state))
    throw invalid()
  return { ...dates(value, v.state === 'NOT_PREPARED'), state: v.state }
}
export function projectPreparationCheck(value: unknown): PreparationCheck {
  const v = value as PreparationCheck | null
  if (
    !v ||
    v.policyVersion !== 'P10_V1' ||
    ![
      'READY_TO_PREPARE',
      'INSUFFICIENT_OVERLAP',
      'COOPERATION_NOT_ENDED',
      'SOURCE_UNAVAILABLE',
      'ALREADY_PREPARED',
    ].includes(v.state)
  )
    throw invalid()
  return { state: v.state, policyVersion: 'P10_V1' }
}
export const windowApi = {
  async read(team: string, target: string) {
    return projectWindow((await http.get<{ data: unknown }>(base(team, target))).data.data)
  },
  async checkPreparation(team: string, target: string) {
    return projectPreparationCheck(
      (await http.get<{ data: unknown }>(base(team, target) + '/preparation-check')).data.data,
    )
  },
  async prepare(team: string, target: string, key: string) {
    const value = (
      await http.post<{ data: unknown }>(
        base(team, target),
        { policyVersion: 'P10_V1', confirmed: true },
        { headers: { 'Idempotency-Key': key } },
      )
    ).data.data
    if (!value || (value as { prepared?: unknown }).prepared !== true) throw invalid()
    return { ...dates(value, false), prepared: true as const }
  },
}
