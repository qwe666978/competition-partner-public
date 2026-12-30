import type { OutboundLink, PublicLink } from './types'

export function checkedLink(
  value: OutboundLink,
  expected: PublicLink,
  scopeId: string,
  revisionId: string,
): OutboundLink {
  const invalid = () => new Error('链接信息与当前已审版本不一致，请刷新赛事后重试。')
  if (
    !value ||
    !['ANNOUNCEMENT', 'REGISTRATION'].includes(value.type) ||
    value.id !== expected.id ||
    value.type !== expected.type ||
    value.scopeId !== scopeId ||
    value.revisionId !== revisionId ||
    value.asciiHost !== expected.asciiHost ||
    value.unicodeHost !== expected.unicodeHost ||
    typeof value.url !== 'string' ||
    value.url.length > 2048 ||
    /[\s\\]/u.test(value.url) ||
    Array.from(value.url).some(
      (character) => character.charCodeAt(0) <= 31 || character.charCodeAt(0) === 127,
    ) ||
    !['UNKNOWN', 'NOT_OPEN', 'OPEN', 'CLOSED', 'SUSPENDED'].includes(value.registrationStatus) ||
    !Number.isFinite(Date.parse(value.sourceVerifiedAt)) ||
    !Number.isFinite(Date.parse(value.evaluatedAt)) ||
    /%(?:0[0-9a-f]|1[0-9a-f]|7f|5c)/i.test(value.url)
  )
    throw invalid()
  try {
    const parsed = new URL(value.url)
    if (
      !['http:', 'https:'].includes(parsed.protocol) ||
      parsed.username ||
      parsed.password ||
      parsed.hostname !== value.asciiHost ||
      !parsed.hostname.includes('.') ||
      !/[a-z]/i.test(parsed.hostname.split('.').at(-1) ?? '') ||
      (parsed.port && !['80', '443'].includes(parsed.port))
    )
      throw invalid()
  } catch {
    throw invalid()
  }
  return { ...value }
}

export function sameDestination(first: OutboundLink, latest: OutboundLink): boolean {
  return (
    first.id === latest.id &&
    first.scopeId === latest.scopeId &&
    first.revisionId === latest.revisionId &&
    first.type === latest.type &&
    first.url === latest.url &&
    first.asciiHost === latest.asciiHost &&
    first.unicodeHost === latest.unicodeHost &&
    first.sourceVerifiedAt === latest.sourceVerifiedAt
  )
}
