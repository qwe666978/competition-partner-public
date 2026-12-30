import { expect, it } from 'vitest'
import { buildSave, fromDraft, canSave, positionMemberCount } from './form'
import { draft, source, options } from './testFixtures'
it('preserves stable codes, hard requirements and unchanged microsecond deadline', () => {
  const f = fromDraft(draft)
  const b = buildSave(f, draft, source, options, true)
  expect(b.positions[0]).not.toHaveProperty('id')
  expect(b.positions[0]?.skills[0]).toEqual({
    skillId: 4,
    requiredLevel: 3,
    importance: 2,
    hardRequired: true,
  })
  expect(b.content.recruitmentDeadline).toBe(draft.team.recruitmentDeadline)
  expect(b.expectedVersion).toBe(1)
})
it('requires explicit acknowledgment', () => {
  expect(() => buildSave(fromDraft(draft), draft, source, options, false)).toThrow('明确确认')
})
it('rejects inconsistent totals and missing captain', () => {
  const f = fromDraft(draft)
  f.positions[0]!.targetCount = 2
  expect(() => buildSave(f, draft, source, options, true)).toThrow('总和')
  f.positions[0]!.targetCount = 3
  f.captainPositionCode = 'missing'
  expect(() => buildSave(f, draft, source, options, true)).toThrow('队长')
})
it('does not delete the referenced captain position', () => {
  const f = fromDraft(draft)
  f.positions[0]!.code = 'NEW'
  f.captainPositionCode = 'NEW'
  expect(() => buildSave(f, draft, source, options, true)).toThrow('保留')
})
it('requires coarse city for offline work', () => {
  const f = fromDraft(draft)
  f.cooperationMode = 'OFFLINE'
  expect(() => buildSave(f, draft, source, options, true)).toThrow('城市')
  f.cityText = '演示城市'
  expect(buildSave(f, draft, source, options, true).cityText).toBe('演示城市')
})
it('rejects duplicate or unknown skills and invalid levels', () => {
  const f = fromDraft(draft)
  f.positions[0]!.skills.push({ ...f.positions[0]!.skills[0]! })
  expect(() => buildSave(f, draft, source, options, true)).toThrow('不重复')
  f.positions[0]!.skills.splice(1)
  f.positions[0]!.skills[0]!.requiredLevel = 6
  expect(() => buildSave(f, draft, source, options, true)).toThrow('等级')
  f.positions[0]!.skills[0]!.requiredLevel = 3
  f.positions[0]!.skills[0]!.skillId = '999'
  expect(() => buildSave(f, draft, source, options, true)).toThrow('有效')
})
it('blocks stale sources, ended events, dissolved teams and unsafe IDs', () => {
  expect(canSave(draft, { ...source, revisionId: '32' })).toBe(false)
  expect(
    canSave(draft, { ...source, content: { ...source.content, eventProgress: 'ENDED' } }),
  ).toBe(false)
  expect(canSave({ ...draft, team: { ...draft.team, lifecycle: 'DISSOLVED' } }, source)).toBe(false)
  expect(() =>
    buildSave(
      fromDraft(draft),
      { ...draft, team: { ...draft.team, competitionRevisionId: '9007199254740993' } },
      { ...source, revisionId: '9007199254740993' },
      options,
      true,
    ),
  ).toThrow('安全')
})
it('rejects past deadlines, unsafe capacities and blank titles', () => {
  const f = fromDraft(draft)
  f.deadline = '2000-01-01T00:00:00'
  expect(() => buildSave(f, draft, source, options, true)).toThrow('截止')
  f.deadline = fromDraft(draft).deadline
  f.capacity = 2.5
  expect(() => buildSave(f, draft, source, options, true)).toThrow('容量')
  f.capacity = 3
  f.positions[0]!.title = ' '
  expect(() => buildSave(f, draft, source, options, true)).toThrow('岗位')
})

it('saves a full multiple-member draft without reassigning positions or transmitting members', () => {
  const multiple = { ...draft, team: { ...draft.team, memberCount: 3 } }
  const body = buildSave(fromDraft(multiple), multiple, source, options, true)
  expect(body.positions[0]?.code).toBe('DEV')
  expect(body).not.toHaveProperty('members')
  expect(body.content.capacity).toBe(3)
})
it('allows repairing a draft that became smaller than the current membership', () => {
  const multiple = { ...draft, team: { ...draft.team, memberCount: 4 } }
  expect(canSave(multiple, source)).toBe(true)
  const f = fromDraft(multiple)
  expect(() => buildSave(f, multiple, source, options, true)).toThrow('有效成员数')
  f.capacity = f.positions[0]!.targetCount = 4
  expect(buildSave(f, multiple, source, options, true).content.capacity).toBe(4)
})
it('rejects moving the captain in a multiple-member draft while preserving both codes', () => {
  const multiple = { ...draft, team: { ...draft.team, memberCount: 2 } }
  const f = fromDraft(multiple)
  f.positions[0]!.targetCount = 2
  f.positions.push({
    code: 'DESIGN',
    title: '设计',
    targetCount: 1,
    requirementsText: '',
    skills: [],
  })
  f.captainPositionCode = 'DESIGN'
  expect(() => buildSave(f, multiple, source, options, true)).toThrow('当前队长主岗位')
})
it.each([0, -1, 1.5, Number.NaN, Number.MAX_SAFE_INTEGER + 1])(
  'fails closed for malformed member count %s',
  (memberCount) => {
    expect(canSave({ ...draft, team: { ...draft.team, memberCount } }, source)).toBe(false)
  },
)

it('keeps readonly counts and IDs out of both editable positions and the save request', () => {
  const f = fromDraft(draft)
  expect(f.positions[0]).not.toHaveProperty('memberCount')
  expect(f.positions[0]).not.toHaveProperty('id')
  const body = buildSave(f, draft, source, options, true)
  expect(body.positions[0]).not.toHaveProperty('memberCount')
})
it('uses original occupancy even if an editable position claims zero members', () => {
  const d = structuredClone(draft)
  d.team.memberCount = d.positions[0]!.memberCount = 2
  const f = fromDraft(d)
  f.positions[0]!.targetCount = 1
  f.positions.push({
    code: 'EMPTY',
    title: '空岗',
    targetCount: 2,
    requirementsText: '',
    skills: [],
  })
  Object.assign(f.positions[0]!, { memberCount: 0 })
  expect(() => buildSave(f, d, source, options, true)).toThrow('读取时已占的 2 人')
})
it('preserves occupied non-captain positions when serializing an edited draft', () => {
  const d = structuredClone(draft)
  d.team.memberCount = 2
  d.positions[0]!.targetCount = 2
  d.positions.push({
    id: '42',
    code: 'DESIGN',
    title: '设计',
    targetCount: 1,
    memberCount: 1,
    requirementsText: null,
    skills: [],
  })
  const f = fromDraft(d)
  f.positions.pop()
  f.positions[0]!.targetCount = 3
  expect(() => buildSave(f, d, source, options, true)).toThrow('已有有效成员的岗位必须保留')
})
it('permits correcting an existing undersized target without clamping the reported occupancy', () => {
  const d = structuredClone(draft)
  d.team.memberCount = d.positions[0]!.memberCount = 3
  d.positions[0]!.targetCount = 2
  const f = fromDraft(d)
  expect(canSave(d, source)).toBe(true)
  expect(() => buildSave(f, d, source, options, true)).toThrow('读取时已占的 3 人')
  f.positions[0]!.targetCount = 3
  expect(buildSave(f, d, source, options, true).positions[0]!.targetCount).toBe(3)
  expect(d.positions[0]!.memberCount).toBe(3)
})
it.each([
  undefined,
  null,
  -1,
  1.5,
  Number.NaN,
  Number.POSITIVE_INFINITY,
  Number.MAX_SAFE_INTEGER + 1,
])('does not treat an unavailable occupancy value %s as zero', (value) => {
  const d = structuredClone(draft)
  d.positions[0]!.memberCount = value as number
  expect(positionMemberCount(d.positions, 'DEV')).toBeNull()
  expect(() => buildSave(fromDraft(d), d, source, options, true)).toThrow('占用信息缺失或异常')
})
it('distinguishes a new unsaved position from an existing position with unavailable counts', () => {
  expect(positionMemberCount(draft.positions, 'NEW')).toBe(0)
  expect(positionMemberCount(draft.positions, 'DEV')).toBe(1)
})

it('keeps reversible omissions separate and strips all readonly data', () => {
  const d = structuredClone(draft)
  d.omittedPositions = [{ ...d.positions[0]!, id: '42', code: 'OLD', memberCount: 0 }]
  const f = fromDraft(d)
  expect(f.omittedPositions[0]?.code).toBe('OLD')
  expect(f.omittedPositions[0]).not.toHaveProperty('id')
  expect(f.omittedPositions[0]).not.toHaveProperty('memberCount')
  const body = buildSave(f, d, source, options, true)
  expect(body).not.toHaveProperty('omittedPositions')
  expect(body).not.toHaveProperty('omittedPositionCodes')
  expect(body.positions.map((p) => p.code)).toEqual(['DEV'])
})
it('explicitly declares newly omitted approved roles without changing capacity', () => {
  const d = structuredClone(draft)
  d.positions[0]!.targetCount = 2
  d.positions.push({ ...d.positions[0]!, id: '42', code: 'OLD', targetCount: 1, memberCount: 0 })
  const f = fromDraft(d)
  f.omittedPositions.push(f.positions.pop()!)
  expect(() => buildSave(f, d, source, options, true)).toThrow('总和')
  f.positions[0]!.targetCount = 3
  const body = buildSave(f, d, source, options, true)
  expect(body.omittedPositionCodes).toEqual(['OLD'])
  expect(body.content.capacity).toBe(3)
})
it('restores the same code and skills without claiming a new omission', () => {
  const d = structuredClone(draft)
  d.positions[0]!.targetCount = 2
  d.omittedPositions = [
    { ...d.positions[0]!, id: '42', code: 'OLD', targetCount: 1, memberCount: 0 },
  ]
  const f = fromDraft(d)
  f.positions.push(f.omittedPositions.pop()!)
  const body = buildSave(f, d, source, options, true)
  expect(body.positions[1]?.code).toBe('OLD')
  expect(body.positions[1]?.skills).toEqual(d.omittedPositions[0]!.skills)
  expect(body).not.toHaveProperty('omittedPositionCodes')
})
it('requires restoring an omitted role that has acquired a real member', () => {
  const d = structuredClone(draft)
  d.omittedPositions = [
    { ...d.positions[0]!, id: '42', code: 'OLD', targetCount: 1, memberCount: 1 },
  ]
  const f = fromDraft(d)
  expect(() => buildSave(f, d, source, options, true)).toThrow('已停用岗位请先恢复')
  f.positions.push(f.omittedPositions.pop()!)
  f.positions[0]!.targetCount = 2
  expect(buildSave(f, d, source, options, true).positions[1]?.code).toBe('OLD')
})
it('cannot bypass restored occupancy by manually entering its code or faking editable counts', () => {
  const d = structuredClone(draft)
  d.omittedPositions = [
    { ...d.positions[0]!, id: '42', code: 'OLD', targetCount: 2, memberCount: 2 },
  ]
  const f = fromDraft(d)
  f.positions.push({ ...f.omittedPositions[0]!, targetCount: 1 })
  Object.assign(f.positions[1]!, { memberCount: 0 })
  expect(() => buildSave(f, d, source, options, true)).toThrow('读取时已占的 2 人')
})
it.each([undefined, -1, Number.NaN])('fails closed for omitted occupancy %s', (count) => {
  const d = structuredClone(draft)
  d.omittedPositions = [{ ...d.positions[0]!, id: '42', code: 'OLD', memberCount: count as number }]
  expect(() => buildSave(fromDraft(d), d, source, options, true)).toThrow('占用信息缺失或异常')
})
it('rejects ambiguous duplicate codes in the readonly baseline', () => {
  const d = structuredClone(draft)
  d.omittedPositions = [{ ...d.positions[0]! }]
  expect(() => buildSave(fromDraft(d), d, source, options, true)).toThrow('占用信息缺失或异常')
})
