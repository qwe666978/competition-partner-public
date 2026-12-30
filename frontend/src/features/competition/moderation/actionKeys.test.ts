import { describe, expect, it } from 'vitest'
import { actionKeys, notificationTarget } from './actionKeys'

describe('moderation write and notification boundaries', () => {
  const appealRoutes = [
    '/account/teams/11/received-reviews/21/appeal/decision',
    '/account/teams/11/reviews/21/appeal-decision',
  ]
  it.each(appealRoutes)('allows only the exact appeal result direction %s', (path) => {
    expect(notificationTarget(path)).toBe(path)
  })
  it.each(appealRoutes)('rejects unsafe or noncanonical appeal targets based on %s', (path) => {
    for (const value of [
      'https://evil.test' + path,
      '/' + path,
      'javascript:alert(1)',
      path + '?next=https://evil.test',
      path + '#private',
      path + '/',
      path + '\n',
      path + '\r\n',
      path.replace('/teams/11/', '/teams/../'),
      path.replace('/teams/11/', '/teams/%31%31/'),
      path.replace('/teams/11/', '/teams/0/'),
      path.replace('/teams/11/', '/teams/01/'),
      path.replace('/teams/11/', '/teams/-1/'),
      path.replace('/teams/11/', '/teams/1e3/'),
      path.replace('/21/', '/0/'),
      path.replace('/21/', '/021/'),
      path.replace('/21/', '/-21/'),
      path.replace('/21/', '/%32%31/'),
      path.replace('/account/', '/admin/'),
      path.includes('/received-reviews/')
        ? path.replace('/received-reviews/', '/reviews/')
        : path.replace('/reviews/', '/received-reviews/'),
    ])
      expect(notificationTarget(value), value).toBeNull()
  })
  it.each(appealRoutes)('checks both appeal object IDs at the safe integer limit: %s', (path) => {
    const maximum = path.replace('/11/', '/9007199254740991/').replace('/21/', '/9007199254740991/')
    expect(notificationTarget(maximum)).toBe(maximum)
    expect(notificationTarget(path.replace('/11/', '/9007199254740992/'))).toBeNull()
    expect(notificationTarget(path.replace('/21/', '/9007199254740992/'))).toBeNull()
  })
  it('rejects non-string targets from malformed notification data', () => {
    for (const value of [null, undefined, 11, {}, { toString: 'not a function' }])
      expect(notificationTarget(value)).toBeNull()
  })
  const ownReview =
    '/account/experiences/11111111-1111-4111-8111-111111111111/revisions/1/evidence-reviews/22222222-2222-4222-8222-222222222222'
  it('allows only exact private evidence result routes with safe positive content versions', () => {
    expect(notificationTarget(ownReview)).toBe(ownReview)
    const maximum = ownReview.replace('/revisions/1/', '/revisions/9007199254740991/')
    expect(notificationTarget(maximum)).toBe(maximum)
    for (const target of [
      ownReview + '?next=https://evil.test',
      ownReview + '#proof',
      ownReview + '/',
      'https://evil.test' + ownReview,
      '/' + ownReview,
      ownReview.replace('/revisions/1/', '/revisions/0/'),
      ownReview.replace('/revisions/1/', '/revisions/01/'),
      ownReview.replace('/revisions/1/', '/revisions/9007199254740992/'),
      ownReview.replace('/revisions/1/', '/revisions/1e3/'),
      ownReview.replace('22222222-2222-4222-8222-222222222222', '../private'),
      ownReview.replace('11111111-1111-4111-8111-111111111111', 'bad'),
      ownReview.replace('/account/experiences/', '/admin/experiences/'),
    ])
      expect(notificationTarget(target)).toBeNull()
  })
  it('permits only exact numeric captain application notification routes', () => {
    expect(notificationTarget('/account/teams/11/applications/51')).toBe(
      '/account/teams/11/applications/51',
    )
    for (const path of [
      '/account/teams/0/applications/51',
      '/account/teams/11/applications/51?next=https://evil.test',
      '//evil.test/account/teams/11/applications/51',
      '/account/teams/../applications/51',
    ])
      expect(notificationTarget(path)).toBeNull()
  })
  it('only permits numeric own application result routes', () => {
    expect(notificationTarget('/account/team-applications/51')).toBe(
      '/account/team-applications/51',
    )
    for (const target of [
      '/account/team-applications/0',
      '/account/team-applications/51?next=https://evil.test',
      '//evil.test/account/team-applications/51',
      '/account/team-applications/../51',
    ])
      expect(notificationTarget(target)).toBeNull()
  })
  it('only permits exact numeric owner recruitment result paths', () => {
    expect(notificationTarget('/account/teams/11/submissions/71')).toBe(
      '/account/teams/11/submissions/71',
    )
    for (const value of [
      '/account/teams/0/submissions/71',
      '/account/teams/11/submissions/71?next=https://evil.test',
      '/account/teams/../submissions/71',
      '//evil.test/account/teams/11/submissions/71',
      '/admin/team-recruitment-submissions/71',
    ])
      expect(notificationTarget(value)).toBeNull()
  })
  it('reuses an uncertain write key and changes it when the request changes', () => {
    const keys = actionKeys()
    const first = keys.forRequest('reject', '12', { expectedVersion: 3, reason: '补充材料' })
    expect(keys.forRequest('reject', '12', { expectedVersion: 3, reason: '补充材料' })).toBe(first)
    expect(keys.forRequest('reject', '12', { expectedVersion: 3, reason: '其他原因' })).not.toBe(
      first,
    )
    expect(keys.forRequest('reject', '12', { expectedVersion: 4, reason: '补充材料' })).not.toBe(
      first,
    )
    keys.clear()
    expect(keys.forRequest('reject', '12', { expectedVersion: 3, reason: '补充材料' })).not.toBe(
      first,
    )
  })

  it('only permits known numeric internal notification routes', () => {
    expect(notificationTarget('/account/competition-leads/21')).toBe(
      '/account/competition-leads/21',
    )
    expect(notificationTarget('/account/competition-drafts/12')).toBe(
      '/account/competition-drafts/12',
    )
    expect(notificationTarget('/admin/competition-submissions/15')).toBe(
      '/admin/competition-submissions/15',
    )
    for (const target of [
      'https://example.com',
      '//example.com',
      '/login',
      '/account/competition-leads/1?next=https://example.com',
      '/account/competition-leads/../1',
      '/account/competition-drafts/../1',
      '/account/competition-drafts/1?next=https://example.com',
      'javascript:alert(1)',
    ])
      expect(notificationTarget(target)).toBeNull()
  })
})
