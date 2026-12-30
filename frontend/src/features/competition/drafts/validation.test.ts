import { describe, expect, it } from 'vitest'
import {
  cleanContent,
  cleanIdentity,
  emptyContent,
  emptyIdentity,
  validateContent,
  validateIdentity,
} from './validation'

const categories = [{ code: 'TECHNOLOGY', name: '科技创新' }]
const content = () => ({ ...emptyContent(), title: '测试草稿', categoryCode: 'TECHNOLOGY' })
describe('competition draft input boundaries', () => {
  it('keeps unknown times and member limits missing and does not invent verification', () => {
    expect(validateContent(content(), categories)).toEqual([])
    expect(cleanContent(content())).toMatchObject({
      startsAt: null,
      minMembers: null,
      sourceObservedAt: null,
    })
    expect(cleanContent({ ...content(), summary: '   ' }).summary).toBeNull()
  })
  it('separates no-track identity and does not send server identity IDs back', () => {
    const form = {
      ...emptyIdentity(),
      seriesName: '  测试系列 ',
      organizer: '测试主办方',
      editionCode: '2026',
      editionName: '2026届',
      seriesId: '999',
    }
    expect(validateIdentity(form)).toEqual([])
    expect(cleanIdentity(form).seriesName).toBe('测试系列')
    expect(cleanIdentity(form)).not.toHaveProperty('seriesId')
    expect(validateIdentity({ ...form, scopeName: '假造的默认赛道' })).toContain(
      '无赛道时使用MAIN，赛道名称请留空',
    )
    expect(validateIdentity({ ...form, scopeCode: 'DESIGN' })).toContain('有赛道时请填写赛道名称')
  })
  it('rejects reversed windows, impossible dates, unzoned times and future source observations', () => {
    const invalid = {
      ...content(),
      registrationOpensAt: '2026-11-05T09:00:00Z',
      registrationClosesAt: '2026-11-04T09:00:00Z',
      startsAt: '2026-02-31T09:00:00Z',
      endsAt: '2026-11-06T09:00:00',
      sourceObservedAt: '2026-11-10T00:00:00Z',
    }
    const errors = validateContent(invalid, categories, Date.parse('2026-11-05T00:00:00Z'))
    expect(errors).toContain('报名开始时间必须早于截止时间')
    expect(errors.some((value) => value.startsWith('赛事开始时间须'))).toBe(true)
    expect(errors.some((value) => value.startsWith('赛事结束时间须'))).toBe(true)
    expect(errors).toContain('查看来源时间不能是未来时间')
  })
  it('enforces team integers and distinct safe URL inputs without claiming server security', () => {
    expect(
      validateContent(
        { ...content(), entryMode: 'TEAM', minMembers: 3, maxMembers: 2 },
        categories,
      ),
    ).toContain('团队人数须为1～100之间的整数，最少不能大于最多')
    expect(
      validateContent(
        { ...content(), entryMode: 'TEAM', minMembers: 1.5, maxMembers: 3 },
        categories,
      ),
    ).toContain('团队人数须为1～100之间的整数，最少不能大于最多')
    expect(
      validateContent(
        {
          ...content(),
          announcementUrl: 'javascript:alert(1)',
          registrationUrl: 'https://user:password@example.com',
        },
        categories,
      ),
    ).toHaveLength(2)
    expect(
      validateContent(
        {
          ...content(),
          announcementUrl: 'https://example.com/notice',
          registrationUrl: 'https://register.example.com/',
        },
        categories,
      ),
    ).toEqual([])
  })
})
