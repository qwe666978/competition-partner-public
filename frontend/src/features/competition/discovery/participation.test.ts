import { effectScope, shallowRef } from 'vue'
import { afterEach, expect, it, vi } from 'vitest'
import { source } from '../../team/recruitment/testFixtures'
import { creationBlock, registrationText, useTeamCreation } from './participation'
import { esportsEnabled } from '../../release/features'

afterEach(() => {
  vi.useRealTimers()
  esportsEnabled.value = false
})

it('shows a missing start without suggesting open registration and respects a known cutoff', () => {
  const end = '2027-01-02T00:00:00Z'
  expect(registrationText('UNKNOWN', null, end)).toBe('报名开始时间待核实')
  expect(registrationText('UNKNOWN', end, null)).toBe('报名截止时间待核实')
  expect(registrationText('CLOSED', null, end)).toBe('报名时间已截止')
  expect(registrationText('SUSPENDED', null, end)).toContain('暂停')
  expect(registrationText('UNKNOWN')).toBe('报名时间待核实')
})
it.each([
  ['CANCELLED', '取消'],
  ['ENDED', '结束'],
  ['SUSPENDED', '暂停'],
  ['CLOSED', '截止'],
  ['MISSING_DEADLINE', '缺少'],
  ['MISSING_LIMITS', '人数规则'],
  ['FUTURE_RULE', '暂时无法核对'],
])('a server block %s always wins over a future date', (teamCreationStatus, message) => {
  expect(creationBlock({ ...source, teamCreationStatus }, 0)).toContain(message)
})
it('retains the exact deadline, independent individual and legacy event gates', () => {
  const deadline = Date.parse(source.content.registrationClosesAt!)
  expect(creationBlock(source, deadline - 1)).toBe('')
  expect(creationBlock({ ...source, teamCreationStatus: 'AVAILABLE' }, deadline)).toContain('截止')
  const blocked = (change: Partial<typeof source.content>) =>
    creationBlock({ ...source, content: { ...source.content, ...change } }, 0)
  expect(blocked({ entryMode: 'INDIVIDUAL' })).toContain('个人赛')
  expect(blocked({ eventProgress: 'ENDED' })).toContain('结束')
  expect(blocked({ registrationClosesAt: null })).toContain('缺少')
  expect(blocked({ minMembers: null })).toContain('人数规则')
})
it('removes the team action as the open page crosses the cutoff; an unmounted timer cannot persist', () => {
  vi.useFakeTimers()
  vi.setSystemTime(Date.parse(source.content.registrationClosesAt!) - 1000)
  const scope = effectScope()
  const event = shallowRef(source)
  const gate = scope.run(() => useTeamCreation(event))!
  expect(gate.eligible.value).toBe(true)
  expect(gate.registrationStatus.value).toBe('UNKNOWN')
  vi.advanceTimersByTime(1000)
  expect(gate.eligible.value).toBe(false)
  expect(gate.registrationStatus.value).toBe('CLOSED')
  expect(gate.block.value).toContain('截止')
  event.value = { ...source, registrationStatus: 'SUSPENDED' }
  expect(gate.registrationStatus.value).toBe('SUSPENDED')
  event.value = { ...source, content: { ...source.content, categoryCode: 'ESPORTS' } }
  expect(gate.teamEvent.value).toBe(false)
  scope.stop()
  expect(vi.getTimerCount()).toBe(0)
})
