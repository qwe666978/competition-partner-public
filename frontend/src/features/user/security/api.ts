import { http } from '../../../api/http'
import type { PasswordChange, SecuritySession } from './types'

export const securityApi = {
  async read(): Promise<SecuritySession> {
    return (await http.get<{ data: SecuritySession }>('/me/security')).data.data
  },
  async changePassword(input: PasswordChange): Promise<void> {
    await http.post('/me/password', input)
  },
  async revokeSessions(currentPassword: string): Promise<void> {
    await http.post('/me/sessions/revoke', { currentPassword })
  },
}
