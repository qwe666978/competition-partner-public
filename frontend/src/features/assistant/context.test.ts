import { expect, it } from 'vitest'
import { competitionPreview, positionPreview, emptyPreview, localActions } from './context'
import type { Item } from '../matching/recommendations/api'
const example = {
  userId: null,
  categoryCode: 'SPORTS',
  teamId: '67891',
  positionTitle: '隐藏岗位',
  teamName: '隐藏队名',
  positionCode: 'SECRET',
  status: 'RANKED',
  score: 75,
  parts: [
    { feature: 'V', weight: 0.25, known: true, contribution: 20 },
    { feature: 'Venu', weight: 0.2, known: false, contribution: 0 },
    { feature: '隐藏队员', weight: 0.2, known: true, contribution: 5 },
  ],
  reasons: ['隐藏原因'],
  confirmation: '隐藏确认信息',
  missing: ['隐藏缺失项'],
} as Item

it('creates a draft using only recognized features, fixed labels and numbers', () => {
  const p = positionPreview(example)!
  expect(p.draft).toContain('自述水平贡献 20 分')
  expect(p.draft).toContain('可达场地')
  expect(JSON.stringify(p)).not.toMatch(/隐藏|SECRET|67891/)
})
it('never prepares an explanation for another user or disabled domain', () => {
  expect(positionPreview({ ...example, userId: '42' })).toBeNull()
  expect(positionPreview({ ...example, categoryCode: 'ESPORTS' })).toBeNull()
  expect(competitionPreview('ESPORTS', 'TEAM', 'OPEN')).toBeNull()
  expect(competitionPreview('TECHNOLOGY', '私人信息', 'OPEN')).toBeNull()
})
it('does not describe unevaluated factors as missing authorizations', () => {
  const preview = positionPreview({ ...example, status: 'NEEDS_CONFIRMATION', score: null })!
  expect(preview.draft).toContain('合作条件待确认')
  expect(preview.draft).not.toMatch(/可达场地|自述水平|待补充|贡献/)
  expect(localActions(preview)[0]?.to).toBe('/account/matching-setup?area=sports')
})
it('uses only local action keys and cannot explain a captain or unrecognized filter', () => {
  const plain = emptyPreview('NO_PUBLIC_POSITIONS', 'TECHNOLOGY')!
  expect(plain.explanation).toContain('无需为此修改授权')
  expect(localActions(plain).map((a) => a.to)).toEqual(['/teams', '/competitions'])
  expect(emptyPreview('NO_VISIBLE_CANDIDATES', 'SPORTS')).toBeNull()
  expect(emptyPreview('NO_AVAILABLE_MATCH', '/外部地址')).toBeNull()
  expect(emptyPreview('NO_AVAILABLE_MATCH', 'ESPORTS')).toBeNull()
  expect(
    localActions({
      ...plain,
      actions: ['https://example.test', 'constructor', 'esports'] as never,
    }),
  ).toEqual([])
})
it.each(['ENDED', 'CANCELLED'])('does not suggest joining a past event %s', (progress) => {
  const p = competitionPreview('TECHNOLOGY', 'TEAM', 'OPEN', progress)!
  expect(p.draft).not.toContain('报名时间窗口内')
  expect(p.explanation).toContain('主办方新公告')
  expect(localActions(p).map((a) => a.to)).toEqual(['/competitions'])
})
it('keeps unknown data unknown and never infers a score or sponsor confirmation', () => {
  const p = positionPreview({ ...example, score: null, status: 'INSUFFICIENT_PROFILE' })!
  expect(p.draft).not.toContain('20 分')
  expect(p.draft).toContain('未显示分数')
  expect(competitionPreview('OTHER', 'TEAM', '保密内容')!.draft).toContain('报名时间待核实')
  expect(competitionPreview('SPORTS', 'INDIVIDUAL', 'CLOSED')!.explanation).toContain(
    '无需在站内建队',
  )
})
