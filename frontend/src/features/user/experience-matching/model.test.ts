import { expect, it, vi } from 'vitest'
import { categories, policy, validSettings, command, toChoice, type Settings } from './model'
import { http } from '../../../api/http'
import { experienceMatchingApi } from './api'
vi.mock('../../../api/http', async (original) => ({
  ...(await original<typeof import('../../../api/http')>()),
  http: { get: vi.fn(), put: vi.fn() },
}))
export const empty = (): Settings => ({
  policyVersion: policy,
  version: 0,
  useForMatching: false,
  displaySummary: false,
  domains: categories.map((categoryCode) => ({ categoryCode, state: 'UNDECLARED', count: null })),
})
it('distinguishes an undeclared empty domain from explicit zero and current self reports', () => {
  const v = empty()
  expect(validSettings(v)).toBe(true)
  v.domains[0] = { categoryCode: 'ACADEMIC', state: 'DECLARED_ZERO', count: 0 }
  expect(validSettings(v)).toBe(false)
  v.version = 1
  expect(validSettings(v)).toBe(true)
  v.domains[1] = { categoryCode: 'TECHNOLOGY', state: 'SELF_REPORTED', count: 2 }
  expect(validSettings(v)).toBe(true)
  expect(toChoice(v).zeroExperienceDomains).toEqual(['ACADEMIC'])
  expect(() => command(v, { ...toChoice(v), zeroExperienceDomains: ['TECHNOLOGY'] })).toThrow()
})
it.each([NaN, -1, 0.5, Number.MAX_SAFE_INTEGER + 1])('rejects unsafe version %s', (version) => {
  expect(validSettings({ ...empty(), version })).toBe(false)
})
it('requires all seven ordered domains and refuses extra response fields', () => {
  expect(validSettings({ ...empty(), domains: empty().domains.slice(1) })).toBe(false)
  expect(validSettings({ ...empty(), domains: [...empty().domains].reverse() })).toBe(false)
  expect(validSettings({ ...empty(), material: 'private' })).toBe(false)
})
it('rejects contradictory grants, duplicate domains and inferred numeric zero', () => {
  expect(validSettings({ ...empty(), version: 1, displaySummary: true })).toBe(false)
  expect(
    validSettings({ ...empty(), domains: empty().domains.map((d) => ({ ...d, count: 0 })) }),
  ).toBe(false)
  expect(() =>
    command(empty(), {
      useForMatching: false,
      displaySummary: false,
      zeroExperienceDomains: ['ARTS', 'ARTS'],
    }),
  ).toThrow()
})
it('validates GET before exposing any fields', async () => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: { ...empty(), awards: [] } } })
  await expect(experienceMatchingApi.read()).rejects.toMatchObject({ status: 502 })
})
it('returns a fixed matching receipt, sends the original key and no actor/count fields', async () => {
  const b = command(empty(), {
    useForMatching: true,
    displaySummary: true,
    zeroExperienceDomains: ['SPORTS', 'ACADEMIC'],
  })
  vi.mocked(http.put).mockResolvedValue({
    data: {
      data: {
        policyVersion: policy,
        version: 1,
        useForMatching: true,
        displaySummary: true,
        zeroExperienceDomains: ['ACADEMIC', 'SPORTS'],
      },
    },
  })
  const receipt = await experienceMatchingApi.save(b, 'operation-key-123456')
  expect(http.put).toHaveBeenLastCalledWith('/me/experience-matching-settings', b, {
    headers: { 'Idempotency-Key': 'operation-key-123456' },
  })
  expect(receipt).not.toHaveProperty('domains')
})
it('treats an unexpected success receipt as uncertain instead of applying it', async () => {
  vi.mocked(http.put).mockResolvedValue({
    data: {
      data: {
        policyVersion: policy,
        version: 9,
        useForMatching: true,
        displaySummary: false,
        zeroExperienceDomains: [],
      },
    },
  })
  await expect(
    experienceMatchingApi.save(command(empty(), toChoice(empty())), 'operation-key-123456'),
  ).rejects.toMatchObject({ status: 502 })
})
