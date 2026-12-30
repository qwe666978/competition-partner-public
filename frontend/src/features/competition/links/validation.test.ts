import { describe, it, expect } from 'vitest'
import { checkedLink, sameDestination } from './validation'
import type { PublicLink, OutboundLink } from './types'
const summary: PublicLink = {
  id: '71',
  type: 'ANNOUNCEMENT',
  asciiHost: 'example.com',
  unicodeHost: 'example.com',
  url: 'https://example.com/notice',
}
const destination: OutboundLink = {
  ...summary,
  scopeId: '11',
  revisionId: '111',
  sourceVerifiedAt: '2026-11-06T00:00:00Z',
  evaluatedAt: '2026-11-06T01:00:00Z',
  registrationStatus: 'UNKNOWN',
}
describe('retained checked-navigation validation contract', () => {
  it('blocks foreign revisions, identities and malformed or unsafe API URL data', () => {
    const bad = [
      { url: 'javascript:alert(1)' },
      { url: '//example.com/path' },
      { url: 'https://name:pass@example.com/path' },
      { url: 'https://evil.example/path' },
      { url: 'https://example.com:8080/path' },
      { url: 'https://example.com/%0d%0aX:1' },
      { url: 'https://example.com\\@evil.example/path' },
      { scopeId: '22' },
      { revisionId: '222' },
      { type: 'REGISTRATION' as const },
      { id: '72' },
      { asciiHost: 'evil.example' },
      { unicodeHost: '错误的显示域名' },
      { sourceVerifiedAt: '' },
      { evaluatedAt: 'not-a-time' },
      { registrationStatus: 'OFFICIALLY_REGISTERED' },
    ]
    for (const value of bad)
      expect(() => checkedLink({ ...destination, ...value }, summary, '11', '111')).toThrow()
  })

  it('detects a changed path even with the same host', () =>
    expect(
      sameDestination(destination, { ...destination, url: 'https://example.com/changed' }),
    ).toBe(false))
  it('keeps suspension separate from registration success', () =>
    expect(
      checkedLink({ ...destination, registrationStatus: 'SUSPENDED' }, summary, '11', '111')
        .registrationStatus,
    ).toBe('SUSPENDED'))
})
