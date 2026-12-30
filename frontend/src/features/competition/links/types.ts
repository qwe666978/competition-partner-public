export type LinkType = 'ANNOUNCEMENT' | 'REGISTRATION'

export interface PublicLink {
  id: string
  type: LinkType
  asciiHost: string
  unicodeHost: string
  url: string
}

export interface OutboundLink extends PublicLink {
  scopeId: string
  revisionId: string
  url: string
  sourceVerifiedAt: string
  registrationStatus: string
  evaluatedAt: string
}
