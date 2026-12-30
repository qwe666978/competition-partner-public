import type { Page, PublicCompetition, PublicItem } from '../moderation/types'

export type RegistrationStatus = 'UNKNOWN' | 'NOT_OPEN' | 'OPEN' | 'CLOSED'
export interface DiscoveryFilters {
  page: number
  q: string
  categoryCode: string
  entryMode: string
  teamCreatable: string
  locationMode: string
  location: string
  registrationStatus: string
  eventProgress: string
  closesFrom: string
  closesBefore: string
  sort: 'VERIFIED_DESC' | 'DEADLINE_ASC'
}
export interface DiscoveryPage extends Page<PublicItem> {
  evaluatedAt: string
}
export interface FavoriteState {
  id: string
  favorited: boolean
}
export interface FavoriteItem {
  id: string
  available: boolean
  competition: PublicItem | null
  favoritedAt: string
}
export interface FavoritePage extends Page<FavoriteItem> {
  evaluatedAt: string
}
export type { PublicCompetition, PublicItem }
