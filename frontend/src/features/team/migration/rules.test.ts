import { expect, it } from 'vitest'
import { context } from './testFixtures'
import {
  adjustmentLabel,
  blockerLabel,
  consistentContext,
  migrationReady,
  migrationRequest,
} from './rules'

it('builds only a version-bound explicit migration command, preserving creation context', () => {
  const c = structuredClone(context)
  expect(migrationReady(c)).toBe(true)
  expect(migrationRequest(c, '  核对合成新版  ')).toEqual({
    expectedVersion: 4,
    expectedBoundRevisionId: 31,
    targetCompetitionRevisionId: 32,
    reason: '核对合成新版',
    confirmed: true,
    eligibilityAcknowledged: true,
  })
  expect(c).toEqual(context)
})
it.each([
  'version',
  'memberCount',
  'source',
  'bound',
  'scope',
  'deadline',
  'rules',
  'suspension',
  'progress',
])('rejects mismatched independent snapshots: %s', (change) => {
  const c = structuredClone(context)
  if (change === 'version') c.preview.teamVersion++
  if (change === 'memberCount') c.preview.memberCount++
  if (change === 'source') c.source!.revisionId = '99'
  if (change === 'bound') c.preview.boundRevisionId = '99'
  if (change === 'scope') c.source!.id = '99'
  if (change === 'deadline') c.source!.content.registrationClosesAt = '2098-02-01T00:00:00Z'
  if (change === 'rules') c.source!.content.maxMembers = 8
  if (change === 'suspension') c.source!.content.registrationSuspension = 'SUSPENDED'
  if (change === 'progress') c.source!.content.eventProgress = 'CANCELLED'
  expect(consistentContext(c)).toBe(false)
  expect(migrationReady(c)).toBe(false)
})
it('allows known draft repairs and a closed switch without pretending to repair or reopen', () => {
  const c = structuredClone(context)
  c.team.recruitmentStatus = 'CLOSED'
  c.preview.draftAdjustments = ['CAPACITY_ADJUSTMENT_REQUIRED', 'DEADLINE_ADJUSTMENT_REQUIRED']
  expect(migrationReady(c)).toBe(true)
  expect(migrationRequest(c, '核对')).not.toHaveProperty('capacity')
  expect(c.team.recruitmentStatus).toBe('CLOSED')
})
it.each([
  'ended',
  'unknownSwitch',
  'memberCount',
  'version',
  'unknownAdjustment',
  'blocker',
  'unsafeId',
  'missingSource',
])('fails closed for an unusable context: %s', (change) => {
  const c = structuredClone(context)
  if (change === 'ended') c.team.lifecycle = 'COMPLETED'
  if (change === 'unknownSwitch') c.team.recruitmentStatus = 'UNKNOWN'
  if (change === 'memberCount') c.team.memberCount = c.preview.memberCount = 0
  if (change === 'version') c.team.version = c.preview.teamVersion = 1.5
  if (change === 'unknownAdjustment') c.preview.draftAdjustments = ['NEW_RULE']
  if (change === 'blocker') c.preview.blockers = ['NEW_BLOCKER'] // Even an inconsistent true flag cannot override this.
  if (change === 'unsafeId')
    c.preview.boundRevisionId = c.team.competitionRevisionId = '9007199254740993'
  if (change === 'missingSource') c.source = null
  expect(migrationReady(c)).toBe(false)
  expect(() => migrationRequest(c, '核对')).toThrow()
})
it.each(['', '  ', '长'.repeat(801)])('does not accept an empty or oversized reason', (reason) => {
  expect(() => migrationRequest(context, reason)).toThrow()
})
it('explains known conflicts and keeps unknown rules visible rather than calling them satisfied', () => {
  expect(blockerLabel('PENDING_RECRUITMENT_REVIEW')).toContain('撤回')
  expect(blockerLabel('MEMBERS_EXCEED_LIMIT')).toContain('不会自动移除')
  expect(blockerLabel('FUTURE')).toContain('未识别')
  for (const code of ['constructor', '__proto__']) {
    const c = structuredClone(context)
    c.preview.draftAdjustments = [code]
    expect(migrationReady(c)).toBe(false)
    expect(blockerLabel(code)).toContain('未识别')
    expect(adjustmentLabel(code)).toContain('未识别')
  }
  expect(adjustmentLabel('DEADLINE_ADJUSTMENT_REQUIRED')).toContain('不会自动修改')
})
