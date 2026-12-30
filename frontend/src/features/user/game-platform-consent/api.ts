import { ApiError, http } from '../../../api/http'
import { validVersion, type Consent } from '../personal-sport/model'
const path = '/me/game-platform-matching-consent'
const invalid = () =>
  new ApiError(502, {
    code: 'GAME_PLATFORM_CONSENT_CONTRACT_INVALID',
    message: '游戏平台意愿匹配授权响应无法核对，请重新读取服务器状态，不要重复保存。',
  })
function parse(value: unknown): Consent {
  if (!value || typeof value !== 'object') throw invalid()
  const c = value as Consent
  if (
    Object.keys(c).sort().join(',') !== 'useForMatching,version' ||
    !validVersion(c.version) ||
    typeof c.useForMatching !== 'boolean' ||
    (c.version === 0 && c.useForMatching)
  )
    throw invalid()
  return { version: c.version, useForMatching: c.useForMatching }
}
export const gamePlatformConsentApi = {
  async read() {
    return parse((await http.get(path)).data.data)
  },
  async save(expectedVersion: number, useForMatching: boolean) {
    if (
      !validVersion(expectedVersion) ||
      expectedVersion >= Number.MAX_SAFE_INTEGER ||
      typeof useForMatching !== 'boolean'
    )
      throw new Error('请核对授权选择并重新读取可安全编辑的版本。')
    const c = parse((await http.put(path, { expectedVersion, useForMatching })).data.data)
    if (c.version !== expectedVersion + 1 || c.useForMatching !== useForMatching) throw invalid()
    return c
  },
}
