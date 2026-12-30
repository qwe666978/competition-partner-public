import { beforeEach, expect, it, vi } from 'vitest'
import { http } from '../../api/http'
import { projectWindow, validWindowId, windowApi, projectPreparationCheck } from './window-api'
vi.mock('../../api/http', async (original) => ({
  ...(await original<typeof import('../../api/http')>()),
  http: { get: vi.fn(), post: vi.fn() },
}))
beforeEach(() => vi.resetAllMocks())
it.each([
  'READY_TO_PREPARE',
  'INSUFFICIENT_OVERLAP',
  'COOPERATION_NOT_ENDED',
  'SOURCE_UNAVAILABLE',
  'ALREADY_PREPARED',
] as const)('projects preparation %s to two fields only', (state) => {
  expect(
    projectPreparationCheck({
      state,
      policyVersion: 'P10_V1',
      overlapMicros: 99,
      sourceRevisionId: 'private',
    }),
  ).toEqual({ state, policyVersion: 'P10_V1' })
})
it.each([
  null,
  { state: 'ELIGIBLE', policyVersion: 'P10_V1' },
  { state: 'READY_TO_PREPARE', policyVersion: 'OTHER' },
])('rejects a misleading preparation contract %j', (v) =>
  expect(() => projectPreparationCheck(v)).toThrow(),
)
it('check only reads the dedicated endpoint', async () => {
  vi.mocked(http.get).mockResolvedValue({
    data: { data: { state: 'READY_TO_PREPARE', policyVersion: 'P10_V1' } },
  })
  expect((await windowApi.checkPreparation('11', '2')).state).toBe('READY_TO_PREPARE')
  expect(http.get).toHaveBeenCalledWith('/me/teams/11/cooperation-windows/2/preparation-check')
  expect(http.post).not.toHaveBeenCalled()
})
it('invalid preparation ids fail before a request', async () => {
  await expect(windowApi.checkPreparation('11', 'bad')).rejects.toThrow()
  expect(http.get).not.toHaveBeenCalled()
})
const ready = () => ({
  state: 'WINDOW_OPEN',
  policyVersion: 'P10_V1',
  terminationAt: '2026-11-01T00:00:00.123456Z',
  opensAt: '2026-11-03T00:00:00.123456Z',
  closesAt: '2026-12-01T00:00:00.123456Z',
})
it('projects only authorized window dates and strips private source details', () => {
  expect(projectWindow({ ...ready(), sourceRevisionId: 'private', overlapMicros: 99 })).toEqual(
    ready(),
  )
})
it('not prepared is explicit with null dates', () => {
  expect(
    projectWindow({
      state: 'NOT_PREPARED',
      policyVersion: 'P10_V1',
      terminationAt: null,
      opensAt: null,
      closesAt: null,
    }).state,
  ).toBe('NOT_PREPARED')
})
it.each([
  { state: 'ELIGIBLE' },
  { policyVersion: 'OTHER' },
  { opensAt: null },
  { terminationAt: 'invalid' },
  { opensAt: '2026-11-03T00:00:00.123457Z' },
  { closesAt: '2026-12-03T00:00:00.123456Z' },
  { state: 'NOT_PREPARED' },
  { terminationAt: '2026-02-30T00:00:00Z' },
])('rejects incomplete or misleading window contracts %j', (change) =>
  expect(() => projectWindow({ ...ready(), ...change })).toThrow(),
)
it('ids remain exact long strings and never coerce unsafe identifiers', async () => {
  for (const id of ['0', '01', '-1', '1/2', '9223372036854775808'])
    expect(validWindowId(id)).toBe(false)
  expect(validWindowId('9223372036854775807')).toBe(true)
  await expect(windowApi.read('bad', '2')).rejects.toThrow()
  expect(http.get).not.toHaveBeenCalled()
})
it('read uses only team and target, with a least-field result', async () => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: ready() } })
  expect(await windowApi.read('11', '2')).toEqual(ready())
  expect(http.get).toHaveBeenCalledWith('/me/teams/11/cooperation-windows/2')
})
it('prepare sends fixed confirmation and original key and validates its receipt', async () => {
  const view = ready()
  const receipt = {
    policyVersion: view.policyVersion,
    terminationAt: view.terminationAt,
    opensAt: view.opensAt,
    closesAt: view.closesAt,
  }
  vi.mocked(http.post).mockResolvedValue({
    data: { data: { ...receipt, prepared: true, preparedBy: 'private' } },
  })
  expect(await windowApi.prepare('11', '2', 'original-key')).toEqual({ ...receipt, prepared: true })
  expect(http.post).toHaveBeenCalledWith(
    '/me/teams/11/cooperation-windows/2',
    { policyVersion: 'P10_V1', confirmed: true },
    { headers: { 'Idempotency-Key': 'original-key' } },
  )
  vi.mocked(http.post).mockResolvedValue({ data: { data: { ...receipt, prepared: false } } })
  await expect(windowApi.prepare('11', '2', 'original-key')).rejects.toThrow()
})
