import { beforeEach, expect, it, vi } from 'vitest'
import { gamePlatformConsentApi as api } from './api'
import { http } from '../../../api/http'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn(), put: vi.fn() },
}))
beforeEach(() => vi.resetAllMocks())
it('读取单独授权，不调用私人游戏平台意愿或词典接口', async () => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: { version: 0, useForMatching: false } } })
  expect(await api.read()).toEqual({ version: 0, useForMatching: false })
  expect(http.get).toHaveBeenCalledExactlyOnceWith('/me/game-platform-matching-consent')
})
it.each([
  null,
  {},
  { version: 0, useForMatching: true },
  { version: -1, useForMatching: false },
  { version: 1.1, useForMatching: false },
  { version: 1, useForMatching: 'true' },
  { version: 1, useForMatching: true, userId: '8' },
])('拒绝畸形读取%j', async (value) => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: value } })
  await expect(api.read()).rejects.toThrow()
})
it('保存只发当前版本及明确布尔选择', async () => {
  vi.mocked(http.put).mockResolvedValue({ data: { data: { version: 4, useForMatching: true } } })
  expect(await api.save(3, true)).toEqual({ version: 4, useForMatching: true })
  expect(http.put).toHaveBeenCalledExactlyOnceWith('/me/game-platform-matching-consent', {
    expectedVersion: 3,
    useForMatching: true,
  })
})
it.each([
  { version: 3, useForMatching: true },
  { version: 4, useForMatching: false },
  { version: 4, useForMatching: true, extra: 'private' },
])('不接受错误成功回执%j', async (value) => {
  vi.mocked(http.put).mockResolvedValue({ data: { data: value } })
  await expect(api.save(3, true)).rejects.toThrow()
})
it.each([-1, 0.5, Number.MAX_SAFE_INTEGER, Number.NaN])('不发送不安全版本%s', async (version) => {
  await expect(api.save(version, true)).rejects.toThrow()
  expect(http.put).not.toHaveBeenCalled()
})
