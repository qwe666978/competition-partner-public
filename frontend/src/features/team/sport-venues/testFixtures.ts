import { context as base } from '../sport/testFixtures'
import type { Context } from './api'
import type { City, Venue, Rule } from './model'
export const city: City = { id: '101', regionName: '合成地区', cityName: '合成城', enabled: true }
export const otherCity: City = { ...city, id: '102', cityName: '合成第二城' }
export const venues: Venue[] = Array.from({ length: 6 }, (_, i) => ({
  id: String(201 + i),
  code: `SYNTH_V_${i}`,
  name: `合成场地${i}`,
  enabled: true,
}))
export const selected: Rule = { mode: 'SELECTED', city, venues: [venues[0]!] }
export const context: Context = {
  ...base,
  draft: {
    teamId: '11',
    teamVersion: 1,
    reviewStatus: 'DRAFT',
    lifecycle: 'ACTIVE',
    sportVenueRequirement: { mode: 'UNKNOWN', city: null, venues: [] },
  },
}
