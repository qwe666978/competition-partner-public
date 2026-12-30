import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { matchingConsentApi } from './api'
vi.mock('../../../api/http', () => ({ http: { get: vi.fn(), put: vi.fn() } }))
beforeEach(() => vi.resetAllMocks())
it('GET仅当前本人路由，PUT完整发送选择', async () => {
  const data = { version: 1, useFields: ['SKILLS'], displayFields: [] }
  vi.mocked(http.get).mockResolvedValue({ data: { data } })
  expect(await matchingConsentApi.read()).toEqual(data)
  expect(http.get).toHaveBeenCalledExactlyOnceWith('/me/matching-consent')
  const body = { expectedVersion: 1, useFields: [], displayFields: [] }
  vi.mocked(http.put).mockResolvedValue({ data: { data: { ...data, version: 2 } } })
  await matchingConsentApi.save(body)
  expect(http.put).toHaveBeenCalledExactlyOnceWith('/me/matching-consent', body)
})
it.each([
  null,
  { version: 9007199254740992, useFields: [], displayFields: [] },
  { version: -1, useFields: [], displayFields: [] },
  { version: 1, useFields: ['UNKNOWN'], displayFields: [] },
  { version: 1, useFields: ['SKILLS', 'SKILLS'], displayFields: [] },
  { version: 1, useFields: [], displayFields: ['SKILLS'] },
  { version: 1, useFields: null, displayFields: [] },
])('异常响应不能成为可保存表单：%j', async (data) => {
  vi.mocked(http.get).mockResolvedValue({ data: { data } })
  await expect(matchingConsentApi.read()).rejects.toThrow('Invalid consent response')
})
