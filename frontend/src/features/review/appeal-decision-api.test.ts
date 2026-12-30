import { beforeEach, it, expect, vi } from 'vitest'
import { http } from '../../api/http'
import {
  appealDecisionApi as api,
  decisionPolicy,
  projectDecision,
  projectDecisionReceipt,
  validDecisionExplanation,
} from './appeal-decision-api'
vi.mock('../../api/http', async (original) => ({
  ...(await original<typeof import('../../api/http')>()),
  http: { get: vi.fn(), post: vi.fn() },
}))
const id = 'a2700cb0-195d-42e8-869a-b47efc89e797',
  at = '2026-11-30T02:00:00.123456Z'
const result = { outcome: 'KEEP_RULES' as const, explanation: ' 双方说明\n ', decidedAt: at }
const receipt = { id, policyVersion: decisionPolicy, outcome: 'KEEP_RULES' as const, decidedAt: at }
beforeEach(() => vi.resetAllMocks())
it('projects exactly three party fields and no private reviewer metadata', () => {
  expect(
    projectDecision({ ...result, reason: 'secret', reviewerId: 'secret', material: 'secret' }),
  ).toEqual(result)
  expect(projectDecisionReceipt({ ...receipt, explanation: 'private' }, id, 'KEEP_RULES')).toEqual(
    receipt,
  )
})
it.each([
  null,
  {},
  { ...result, outcome: 'RESTORE' },
  { ...result, explanation: '' },
  { ...result, explanation: ' \u3000' },
  { ...result, explanation: 10 },
  { ...result, decidedAt: '2026-02-30T00:00:00Z' },
  { ...result, decidedAt: at.replace('Z', '+00:00') },
])('rejects inconsistent party contracts', (v) => expect(() => projectDecision(v)).toThrow())
it.each(['', ' \n\u3000', '😀'.repeat(1001), '\ud800', 'x\udc00'])(
  'rejects invalid explanations',
  (v) => expect(validDecisionExplanation(v)).toBe(false),
)
it('counts Unicode codepoints without trimming original text', () => {
  expect(validDecisionExplanation('😀'.repeat(1000))).toBe(true)
  expect(validDecisionExplanation(' 原文\n ')).toBe(true)
})
it('checks exact task, policy and outcome in receipts', () => {
  for (const v of [
    { ...receipt, id: 'other' },
    { ...receipt, policyVersion: 'old' },
    { ...receipt, outcome: 'HIDE_RECEIVED' },
    { ...receipt, decidedAt: 'bad' },
  ])
    expect(() => projectDecisionReceipt(v, id, 'KEEP_RULES')).toThrow()
})
it('binds each party to a distinct session-based route without reading scores', async () => {
  vi.mocked(http.get).mockResolvedValue({ data: { data: result } })
  await api.received('11', '2')
  expect(http.get).toHaveBeenLastCalledWith('/me/teams/11/received-reviews/2/appeal/decision')
  await api.authored('11', '2')
  expect(http.get).toHaveBeenLastCalledWith('/me/teams/11/reviews/2/appeal-decision')
  expect(http.get).toHaveBeenCalledTimes(2)
})
it('whitelists exact submitted fields and preserves the operation key', async () => {
  vi.mocked(http.post).mockResolvedValue({ data: { data: receipt } })
  await api.decide(
    id,
    {
      policyVersion: decisionPolicy,
      outcome: 'KEEP_RULES',
      explanation: result.explanation,
      confirmed: true,
      actor: 'forged',
    } as Parameters<typeof api.decide>[1],
    'operation-key-123456',
  )
  expect(http.post).toHaveBeenCalledWith(
    '/admin/review-appeal-tasks/' + id + '/decision',
    {
      policyVersion: decisionPolicy,
      outcome: 'KEEP_RULES',
      explanation: result.explanation,
      confirmed: true,
    },
    { headers: { 'Idempotency-Key': 'operation-key-123456' } },
  )
})
it('rejects malformed targets and unconfirmed commands before networking', async () => {
  await expect(api.received('0', '2')).rejects.toThrow()
  await expect(api.authored('11', '9223372036854775808')).rejects.toThrow()
  await expect(
    api.decide(
      id,
      {
        policyVersion: decisionPolicy,
        outcome: 'KEEP_RULES',
        explanation: '说明',
        confirmed: false as unknown as true,
      },
      'operation-key-123456',
    ),
  ).rejects.toThrow()
  expect(http.get).not.toHaveBeenCalled()
  expect(http.post).not.toHaveBeenCalled()
})
