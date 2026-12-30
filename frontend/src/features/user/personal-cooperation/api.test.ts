import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { personalCooperationApi } from './api'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn(), put: vi.fn() },
}))
const empty = { version: 0, mode: 'UNKNOWN', useForMatching: false, displaySummary: false }
const body = {
  expectedVersion: 0,
  mode: 'BOTH_ACCEPTED' as const,
  useForMatching: true,
  displaySummary: false,
}
beforeEach(() => vi.resetAllMocks())
it('reads own fixed endpoint and explicit default only', async () => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: empty } })
  expect(await personalCooperationApi.read()).toEqual(empty)
  expect(http.get).toHaveBeenCalledExactlyOnceWith('/me/cooperation-preference')
})
it.each([
  null,
  {},
  { ...empty, version: '0' },
  { ...empty, version: -1 },
  { ...empty, version: 0.5 },
  { ...empty, version: Number.MAX_SAFE_INTEGER + 1 },
  { ...empty, mode: 'HYBRID' },
  { ...empty, mode: 1 },
  { ...empty, mode: undefined },
  { ...empty, useForMatching: 'false' },
  { ...empty, displaySummary: true },
  { ...empty, mode: 'ONLINE_ONLY' },
  { ...empty, email: 'private' },
])('rejects bad or excessive private response %j', async (data) => {
  vi.mocked(http.get).mockResolvedValue({ data: { data } })
  await expect(personalCooperationApi.read()).rejects.toMatchObject({ status: 502 })
})
it('sends whitelist body, no actor or unrelated fields, no fake replay key', async () => {
  vi.mocked(http.put).mockResolvedValue({
    data: { data: { version: 1, mode: body.mode, useForMatching: true, displaySummary: false } },
  })
  await personalCooperationApi.save({ ...body, userId: 'other' } as typeof body)
  expect(http.put).toHaveBeenCalledExactlyOnceWith('/me/cooperation-preference', body)
})
it.each([
  null,
  { ...empty, version: 1 },
  { version: 1, mode: 'BOTH_ACCEPTED', useForMatching: true, displaySummary: true },
  { version: 2, mode: 'BOTH_ACCEPTED', useForMatching: true, displaySummary: false },
])('mismatched receipt is uncertain %j', async (data) => {
  vi.mocked(http.put).mockResolvedValue({ data: { data } })
  await expect(personalCooperationApi.save(body)).rejects.toMatchObject({ status: 502 })
})
it('inconsistent body never leaves browser', async () => {
  await expect(
    personalCooperationApi.save({ ...body, useForMatching: false, displaySummary: true }),
  ).rejects.toThrow()
  expect(http.put).not.toHaveBeenCalled()
})
