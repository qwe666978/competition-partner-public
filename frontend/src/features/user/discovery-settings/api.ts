import { http } from '../../../api/http'

export interface DiscoverySettings {
  enabled: boolean
  version: number
}
export interface DiscoveryUpdate {
  expectedVersion: number
  enabled: boolean
}

function settings(value: DiscoverySettings): DiscoverySettings {
  if (
    !value ||
    typeof value.enabled !== 'boolean' ||
    !Number.isSafeInteger(value.version) ||
    value.version < 0
  )
    throw new Error('Invalid discovery settings response')
  return { enabled: value.enabled, version: value.version }
}

export const discoverySettingsApi = {
  async read(): Promise<DiscoverySettings> {
    return settings(
      (await http.get<{ data: DiscoverySettings }>('/me/discovery-settings')).data.data,
    )
  },
  async save(body: DiscoveryUpdate): Promise<DiscoverySettings> {
    return settings(
      (await http.put<{ data: DiscoverySettings }>('/me/discovery-settings', body)).data.data,
    )
  },
}
