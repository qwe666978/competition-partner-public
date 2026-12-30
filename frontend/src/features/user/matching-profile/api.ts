import { http } from '../../../api/http'
import type { MatchingProfile, MatchingProfileUpdate, ProfileOptions } from './types'

export const matchingProfileApi = {
  async options(): Promise<ProfileOptions> {
    return (await http.get<{ data: ProfileOptions }>('/profile-options')).data.data
  },
  async read(): Promise<MatchingProfile> {
    return (await http.get<{ data: MatchingProfile }>('/me/matching-profile')).data.data
  },
  async save(body: MatchingProfileUpdate): Promise<MatchingProfile> {
    return (await http.put<{ data: MatchingProfile }>('/me/matching-profile', body)).data.data
  },
}
