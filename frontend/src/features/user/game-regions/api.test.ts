import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { regionSettingsApi as api, validChoice, type Preference, type Parent } from './api'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn(), put: vi.fn() },
}))
const platform: Parent = { id: '2', gameId: '1', code: 'TEST', name: '合成平台', enabled: true }
const region = { id: '3', code: 'REGION', name: '合成区服', enabled: true }
const pref = (version = 0): Preference => ({
  version,
  mode: 'UNKNOWN',
  platform,
  platformSelected: true,
  regions: [],
})
const response = (data: unknown) => ({ data: { data } })
beforeEach(() => vi.resetAllMocks())
it('只读取本人分页清单与指定平台，不携带操作者身份', async () => {
  vi.mocked(http.get)
    .mockResolvedValueOnce(response({ items: [pref()], page: 1, size: 20, total: 1 }))
    .mockResolvedValueOnce(response(pref()))
  await api.list(1)
  await api.read('2')
  expect(http.get).toHaveBeenNthCalledWith(1, '/me/game-region-preferences', {
    params: { page: 1 },
  })
  expect(http.get).toHaveBeenNthCalledWith(2, '/me/game-region-preferences/2')
})
it('保存只发版本、三态和排序后的区服，不发送授权或身份', async () => {
  vi.mocked(http.put).mockResolvedValue(
    response({ ...pref(2), mode: 'SELECTED', regions: [region, { ...region, id: '10' }] }),
  )
  await api.save('2', 1, { mode: 'SELECTED', regionIds: ['10', '3'] })
  expect(http.put).toHaveBeenCalledExactlyOnceWith('/me/game-region-preferences/2', {
    expectedVersion: 1,
    mode: 'SELECTED',
    regionIds: ['3', '10'],
  })
})
it('词典查询使用服务器返回的游戏与平台双层ID', async () => {
  vi.mocked(http.get).mockResolvedValue(
    response({
      items: [{ id: '3', code: 'REGION', name: '合成区服' }],
      page: 1,
      size: 20,
      total: 1,
    }),
  )
  await api.catalog(platform, 1, '%_')
  expect(http.get).toHaveBeenCalledExactlyOnceWith('/matching-games/1/platforms/2/regions', {
    params: { page: 1, size: 20, keyword: '%_' },
  })
})
it.each([
  null,
  {},
  { ...pref(), actorId: '9' },
  { ...pref(), platformSelected: 'true' },
  { ...pref(), platformSelected: false },
  { ...pref(), mode: 'NONE' },
  { ...pref(), platform: { ...platform, gameId: '01' } },
  { ...pref(), platform: { ...platform, privateFile: 'secret' } },
  { ...pref(), platform: { ...platform, id: '8' } },
  { ...pref(1), mode: 'SELECTED', regions: [] },
  { ...pref(1), mode: 'SELECTED', regions: [region, region] },
  { ...pref(1), mode: 'SELECTED', regions: [{ ...region, contact: 'secret' }] },
])('拒绝畸形或不属于当前平台的详情%#', async (value) => {
  vi.mocked(http.get).mockResolvedValue(response(value))
  await expect(api.read('2')).rejects.toThrow()
})
it.each([
  { ...pref(1), mode: 'NONE' },
  { ...pref(3), mode: 'NONE' },
  { ...pref(2), platform: { ...platform, id: '8' }, mode: 'NONE' },
  { ...pref(2), mode: 'SELECTED', regions: [region] },
])('不把错误成功回执当成保存成功%#', async (value) => {
  vi.mocked(http.put).mockResolvedValue(response(value))
  await expect(api.save('2', 1, { mode: 'NONE', regionIds: [] })).rejects.toThrow()
})
it('可读取停用或已移除的历史，并明确清空，不擅自删除历史', async () => {
  const history = {
    ...pref(4),
    platform: { ...platform, enabled: false },
    platformSelected: false,
    mode: 'SELECTED',
    regions: [{ ...region, enabled: false }],
  }
  vi.mocked(http.get).mockResolvedValue(response(history))
  expect((await api.read('2')).regions).toHaveLength(1)
  vi.mocked(http.put).mockResolvedValue(
    response({ ...history, version: 5, mode: 'UNKNOWN', regions: [] }),
  )
  await api.save('2', 4, { mode: 'UNKNOWN', regionIds: [] })
})
it.each(['0', '01', '-1', '9223372036854775808'])('非法平台ID%s不发请求', async (id) => {
  await expect(api.read(id)).rejects.toThrow()
  expect(http.get).not.toHaveBeenCalled()
})
it.each([-1, 0.5, Number.MAX_SAFE_INTEGER, Number.NaN])(
  '不发送不安全保存版本%s',
  async (version) => {
    await expect(api.save('2', version, { mode: 'NONE', regionIds: [] })).rejects.toThrow()
    expect(http.put).not.toHaveBeenCalled()
  },
)
it.each([
  { mode: 'SELECTED', regionIds: [] },
  { mode: 'NONE', regionIds: ['3'] },
  { mode: 'SELECTED', regionIds: ['3', '3'] },
  { mode: 'SELECTED', regionIds: ['1', '2', '3', '4', '5', '6'] },
  { mode: 'SELECTED', regionIds: ['01'] },
])('无效选择不发保存请求%#', async (choice) => {
  expect(validChoice(choice as Parameters<typeof validChoice>[0])).toBe(false)
  await expect(api.save('2', 1, choice as Parameters<typeof validChoice>[0])).rejects.toThrow()
  expect(http.put).not.toHaveBeenCalled()
})
it('列表拒绝重复平台、超额项和不一致分页', async () => {
  for (const value of [
    { items: [pref(), pref()], page: 1, size: 20, total: 2 },
    { items: [pref()], page: 2, size: 20, total: 1 },
  ]) {
    vi.mocked(http.get).mockResolvedValue(response(value))
    await expect(api.list(1)).rejects.toThrow()
  }
})
it('停用父平台不查询词典，错误父ID和超长搜索也不发请求', async () => {
  for (const parent of [
    { ...platform, enabled: false },
    { ...platform, gameId: '01' },
  ])
    await expect(api.catalog(parent, 1, '')).rejects.toThrow()
  await expect(api.catalog(platform, 1, 'a'.repeat(61))).rejects.toThrow()
  expect(http.get).not.toHaveBeenCalled()
})
