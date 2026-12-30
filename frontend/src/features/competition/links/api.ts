import { http } from '../../../api/http'
import type { OutboundLink } from './types'

export const outboundApi = {
  async read(id: string): Promise<OutboundLink> {
    return (await http.get<{ data: OutboundLink }>(`/competition-links/${encodeURIComponent(id)}`))
      .data.data
  },
}
