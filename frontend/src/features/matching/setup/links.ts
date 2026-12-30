import { esportsEnabled } from '../../release/features'

export const areas = { general: '知识与创作', sports: '体育', esports: '电竞' } as const
export type Area = keyof typeof areas

// Only public category keys can influence the destination. No private IDs or return URLs.
export function allowedArea(area: unknown): Area {
  if (area === 'sports' || (area === 'esports' && esportsEnabled.value)) return area
  return 'general'
}

export function setupLink(category: string) {
  const area = category === 'SPORTS' ? 'sports' : category === 'ESPORTS' ? 'esports' : 'general'
  return '/account/matching-setup?area=' + allowedArea(area)
}
