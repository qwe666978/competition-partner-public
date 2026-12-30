import { ApiError, http } from '../../../api/http'
import {
  isChoice,
  toChoice,
  updateBody,
  type CooperationPreference,
  type CooperationUpdate,
} from './model'
const path = '/me/cooperation-preference'
const invalid = () =>
  new ApiError(502, {
    code: 'PERSONAL_COOPERATION_CONTRACT_INVALID',
    message: '个人合作方式响应无法完整核对，请读取服务器状态，不要继续保存。',
  })
function preference(value: unknown): CooperationPreference {
  if (!value || typeof value !== 'object') throw invalid()
  const p = value as CooperationPreference
  if (
    Object.keys(p).sort().join(',') !== 'displaySummary,mode,useForMatching,version' ||
    !isChoice(p) ||
    !Number.isSafeInteger(p.version) ||
    p.version < 0 ||
    (p.version === 0 && (p.mode !== 'UNKNOWN' || p.useForMatching || p.displaySummary))
  )
    throw invalid()
  return { version: p.version, ...toChoice(p) }
}
export const personalCooperationApi = {
  async read(): Promise<CooperationPreference> {
    return preference((await http.get(path)).data.data)
  },
  async save(body: CooperationUpdate): Promise<CooperationPreference> {
    const request = updateBody(body.expectedVersion, body)
    const result = preference((await http.put(path, request)).data.data)
    if (
      result.version !== request.expectedVersion + 1 ||
      result.mode !== request.mode ||
      result.useForMatching !== request.useForMatching ||
      result.displaySummary !== request.displaySummary
    )
      throw invalid()
    return result
  },
}
