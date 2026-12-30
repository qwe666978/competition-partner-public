export interface CompetitionCategory {
  code: string
  name: string
}
export interface DraftIdentity {
  seriesName: string
  organizer: string
  editionCode: string
  editionName: string
  scopeCode: string
  scopeName: string | null
}
export interface DraftContent {
  eventProgress?: 'UNREPORTED' | 'SCHEDULED' | 'ONGOING' | 'ENDED' | 'CANCELLED'
  registrationSuspension?: 'UNREPORTED' | 'SUSPENDED'
  title: string
  categoryCode: string
  summary: string | null
  eligibilityText: string | null
  entryMode: 'UNKNOWN' | 'INDIVIDUAL' | 'TEAM'
  minMembers: number | null
  maxMembers: number | null
  locationMode: 'UNKNOWN' | 'ONLINE' | 'OFFLINE' | 'HYBRID'
  locationText: string | null
  registrationOpensAt: string | null
  registrationClosesAt: string | null
  startsAt: string | null
  endsAt: string | null
  timeZone: string
  announcementUrl: string | null
  registrationUrl: string | null
  sourceObservedAt: string | null
}
export interface CompetitionDraft {
  id: string
  revisionId: string
  revisionNo: number
  reviewNote: string | null
  submittedAt: string | null
  version: number
  reviewStatus: string
  publicationStatus: string
  identity: DraftIdentity & { seriesId: string; eventId: string }
  content: DraftContent
  announcementHost: string | null
  registrationHost: string | null
  sourceVerifiedAt: string | null
  updatedAt: string
}
export interface DraftListItem {
  id: string
  revisionId: string
  revisionNo: number
  version: number
  title: string
  seriesName: string
  editionName: string
  scopeName: string | null
  categoryCode: string
  reviewStatus: string
  publicationStatus: string
  updatedAt: string
}
export interface DraftPage {
  items: DraftListItem[]
  page: number
  size: number
  total: number
}
export interface DraftCreate {
  identity: DraftIdentity
  content: DraftContent
}
