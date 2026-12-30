import { ApiError, http } from '../../../api/http'
import {
  validSettings,
  validReceipt,
  validChoice,
  ordered,
  type Settings,
  type Command,
  type Receipt,
} from './model'
const path = '/me/experience-matching-settings'
const invalid = () =>
  new ApiError(502, {
    code: 'EXPERIENCE_SETTINGS_CONTRACT_INVALID',
    message: '经验设置响应无法完整核对，请重新读取或恢复原请求。',
  })
export const experienceMatchingApi = {
  async read(): Promise<Settings> {
    const value: unknown = (await http.get(path)).data.data
    if (!validSettings(value)) throw invalid()
    return structuredClone(value)
  },
  async save(body: Command, key: string): Promise<Receipt> {
    if (!/^[A-Za-z0-9_-]{16,100}$/.test(key) || body.confirmed !== true)
      throw new Error('请明确确认本次保存。')
    // Send only the fixed command fields; no client actor, count or state is trusted.
    const request: Command = {
      policyVersion: body.policyVersion,
      expectedVersion: body.expectedVersion,
      useForMatching: body.useForMatching,
      displaySummary: body.displaySummary,
      zeroExperienceDomains: [...body.zeroExperienceDomains],
      confirmed: true,
    }
    if (
      request.policyVersion !== 'EXPERIENCE_MATCHING_SETTINGS_V1' ||
      !Number.isSafeInteger(request.expectedVersion) ||
      request.expectedVersion < 0 ||
      request.expectedVersion >= Number.MAX_SAFE_INTEGER ||
      !validChoice(request)
    )
      throw new Error('请读取当前版本并核对授权后保存。')
    request.zeroExperienceDomains = ordered(request.zeroExperienceDomains)
    const value: unknown = (await http.put(path, request, { headers: { 'Idempotency-Key': key } }))
      .data.data
    if (!validReceipt(value, request)) throw invalid()
    return structuredClone(value)
  },
}
