export interface SecuritySession {
  sessionStartedAt: string
  absoluteExpiresAt: string
}
export interface PasswordChange {
  currentPassword: string
  newPassword: string
}
