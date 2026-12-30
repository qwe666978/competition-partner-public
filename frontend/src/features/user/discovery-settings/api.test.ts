import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { discoverySettingsApi } from './api'
vi.mock('../../../api/http', () => ({ http: { get: vi.fn(), put: vi.fn() } }))
beforeEach(() => vi.resetAllMocks())
it('只查询本人路由并完整提交两字段', async () => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: { enabled: false, version: 0 } } })
  expect(await discoverySettingsApi.read()).toEqual({ enabled: false, version: 0 })
  expect(http.get).toHaveBeenCalledExactlyOnceWith('/me/discovery-settings')
  const body = { expectedVersion: 0, enabled: true }
  vi.mocked(http.put).mockResolvedValue({ data: { data: { enabled: true, version: 1 } } })
  expect(await discoverySettingsApi.save(body)).toEqual({ enabled: true, version: 1 })
  expect(http.put).toHaveBeenCalledExactlyOnceWith('/me/discovery-settings', body)
})
it.each([
  null,
  { enabled: true, version: 9007199254740992 },
  { enabled: true, version: -1 },
  { enabled: 'true', version: 0 },
  { enabled: 1, version: 0 },
  { version: 0 },
  { enabled: false },
])('拒绝异常读取响应：%j', async (data) => {
  vi.mocked(http.get).mockResolvedValue({ data: { data } })
  await expect(discoverySettingsApi.read()).rejects.toThrow('Invalid discovery settings response')
})
it('保存响应同样必须严格校验', async () => {
  vi.mocked(http.put).mockResolvedValue({ data: { data: { enabled: 'true', version: 1 } } })
  await expect(discoverySettingsApi.save({ enabled: true, expectedVersion: 0 })).rejects.toThrow(
    'Invalid discovery settings response',
  )
})
