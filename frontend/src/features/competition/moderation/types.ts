import type { CompetitionDraft, DraftContent, DraftIdentity } from '../drafts/types'
import type { PublicLink } from '../links/types'

export interface ActionResult {
  id: string
  revisionId: string
  revisionNo: number
  version: number
  reviewStatus: string
  publicationStatus: string
}
export interface Page<T> {
  items: T[]
  page: number
  size: number
  total: number
}
export interface ReviewItem {
  id: string
  revisionId: string
  revisionNo: number
  version: number
  title: string
  categoryCode: string
  submittedAt: string
  assignedToMe: boolean
}
export interface ReviewDetail {
  draft: CompetitionDraft
  assignedToMe: boolean
  events: { action: string; note: string | null; createdAt: string }[]
}
export interface ReviewChecks {
  sourceChecked: boolean
  eligibilityChecked: boolean
  rulesAndDatesChecked: boolean
  domainsChecked: boolean
  duplicatesChecked: boolean
}
export interface PublicItem {
  teamCreationStatus?: string
  eventProgress?: string
  id: string
  revisionId: string
  revisionNo: number
  title: string
  categoryCode: string
  seriesName: string
  organizer: string
  editionName: string
  scopeName: string | null
  registrationOpensAt: string | null
  registrationClosesAt: string | null
  sourceVerifiedAt: string
  entryMode: string
  locationMode: string
  locationText: string | null
  registrationStatus: string
}
export interface PublicCompetition {
  teamCreationStatus?: string
  id: string
  revisionId: string
  revisionNo: number
  identity: DraftIdentity
  content: DraftContent
  announcementHost: string | null
  registrationHost: string | null
  sourceVerifiedAt: string
  registrationStatus: string
  evaluatedAt: string
  links: PublicLink[]
}
export interface Notification {
  id: string
  kind: string
  title: string
  body: string
  targetPath: string
  readAt: string | null
  createdAt: string
}
export interface NotificationPage extends Page<Notification> {
  unreadCount: number
}
