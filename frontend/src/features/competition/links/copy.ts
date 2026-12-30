import type { PublicLink } from './types'

/** Check the displayed address, without DNS, fetching or navigation. Preserve its exact spelling. */
export function copyAddress(link: PublicLink): string {
  if (
    !['ANNOUNCEMENT', 'REGISTRATION'].includes(link.type) ||
    typeof link.url !== 'string' ||
    !link.url ||
    link.url.length > 2048 ||
    /[\s\\]/u.test(link.url) ||
    Array.from(link.url).some((c) => c.charCodeAt(0) <= 31 || c.charCodeAt(0) === 127) ||
    /%(?:0[0-9a-f]|1[0-9a-f]|7f|5c)/i.test(link.url)
  )
    throw new Error('地址格式不正确')
  const parsed = new URL(link.url)
  const suffix = parsed.hostname.split('.').at(-1) ?? ''
  if (
    !['http:', 'https:'].includes(parsed.protocol) ||
    parsed.username ||
    parsed.password ||
    parsed.hostname !== link.asciiHost ||
    !parsed.hostname.includes('.') ||
    !/^[a-z][a-z0-9-]*$/i.test(suffix) ||
    [
      'localhost',
      'local',
      'localdomain',
      'internal',
      'intranet',
      'lan',
      'home',
      'corp',
      'test',
    ].includes(suffix) ||
    parsed.hostname === 'home.arpa' ||
    parsed.hostname.endsWith('.home.arpa') ||
    (parsed.port && !['80', '443'].includes(parsed.port))
  )
    throw new Error('地址格式不正确')
  return link.url
}

export const clipboard = {
  async write(text: string): Promise<void> {
    if (!navigator.clipboard?.writeText) throw new Error('当前浏览器不支持复制')
    await navigator.clipboard.writeText(text)
  },
}
