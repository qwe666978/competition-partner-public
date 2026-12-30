import { expect, it } from 'vitest'
import { isMode, isChoice, toChoice, updateBody, modeHelp } from './model'
it.each(['UNKNOWN', 'ONLINE_ONLY', 'OFFLINE_ONLY', 'BOTH_ACCEPTED'])(
  'accepts explicit personal mode %s',
  (v) => expect(isMode(v)).toBe(true),
)
it.each([
  undefined,
  null,
  1,
  true,
  {},
  [],
  'HYBRID',
  'BOTH_REQUIRED',
  'EITHER',
  'both_accepted',
  '__proto__',
])('does not infer mode %j', (v) => expect(isMode(v)).toBe(false))
it('both accepted includes both required cooperation, unknown stays unknown', () => {
  expect(modeHelp.BOTH_ACCEPTED).toContain('两者都必须')
  expect(modeHelp.UNKNOWN).toContain('不会从原有合作描述自动推断')
})
it('only consistent literal flags are accepted and never silently toggled', () => {
  const p = { mode: 'BOTH_ACCEPTED' as const, useForMatching: false, displaySummary: true }
  expect(isChoice(p)).toBe(false)
  expect(() => updateBody(0, p)).toThrow()
  expect(p.displaySummary).toBe(true)
  for (const v of [
    null,
    {},
    { ...p, useForMatching: 'false' },
    { ...p, useForMatching: true, displaySummary: 1 },
  ])
    expect(isChoice(v)).toBe(false)
  expect(isChoice({ ...p, useForMatching: true })).toBe(true)
})
it('save body copies only explicit fields and version, rejects unsafe versions', () => {
  const p = {
    mode: 'OFFLINE_ONLY' as const,
    useForMatching: false,
    displaySummary: false,
    email: 'private',
  }
  const body = updateBody(0, p)
  expect(body).toEqual({
    expectedVersion: 0,
    mode: 'OFFLINE_ONLY',
    useForMatching: false,
    displaySummary: false,
  })
  expect(toChoice(p)).not.toHaveProperty('email')
  for (const v of [-1, 0.5, NaN, Number.MAX_SAFE_INTEGER]) expect(() => updateBody(v, p)).toThrow()
})
