import { ApiError, http } from '../../api/http'
import { projectWindow, validWindowId, type WindowDates } from './window-api'
export interface Eligibility extends WindowDates {
  state: 'PREPARATION_REQUIRED' | 'ALREADY_REVIEWED' | 'COOLING_OFF' | 'ELIGIBLE' | 'WINDOW_EXPIRED'
  submissionAvailable: boolean
}
export function projectEligibility(value: unknown): Eligibility {
  const v = value as Eligibility | null
  if (
    !v ||
    typeof v.submissionAvailable !== 'boolean' ||
    (v.submissionAvailable && v.state !== 'ELIGIBLE') ||
    ![
      'PREPARATION_REQUIRED',
      'ALREADY_REVIEWED',
      'COOLING_OFF',
      'ELIGIBLE',
      'WINDOW_EXPIRED',
    ].includes(v.state)
  )
    throw new ApiError(502, {
      code: 'ELIGIBILITY_CONTRACT_INVALID',
      message: '评分资格响应无法完整核对，请重新读取。',
    })
  const dates = projectWindow({
    ...v,
    state: v.state === 'PREPARATION_REQUIRED' ? 'NOT_PREPARED' : 'WINDOW_OPEN',
  })
  return {
    state: v.state,
    policyVersion: dates.policyVersion,
    submissionAvailable: v.submissionAvailable,
    terminationAt: dates.terminationAt,
    opensAt: dates.opensAt,
    closesAt: dates.closesAt,
  }
}
export const eligibilityApi = {
  async read(team: string, target: string) {
    if (!validWindowId(team) || !validWindowId(target))
      throw new ApiError(400, { code: 'INVALID_REQUEST', message: '评分资格链接不正确。' })
    return projectEligibility(
      (await http.get<{ data: unknown }>(`/me/teams/${team}/reviews/${target}/eligibility`)).data
        .data,
    )
  },
}
