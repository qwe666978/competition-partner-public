import { http } from '../../../api/http'
import type { DiscoveryFilters, DiscoveryPage, FavoritePage, FavoriteState } from './types'

const favoritePath = (id: string) => `/me/competition-favorites/${encodeURIComponent(id)}`
export const discoveryApi = {
  async list(filters: DiscoveryFilters, size = 20): Promise<DiscoveryPage> {
    return (
      await http.get<{ data: DiscoveryPage }>('/competitions', {
        params: { ...filters, size },
      })
    ).data.data
  },
  async favoriteState(id: string): Promise<FavoriteState> {
    return (await http.get<{ data: FavoriteState }>(favoritePath(id))).data.data
  },
  async setFavorite(id: string, value: boolean): Promise<FavoriteState> {
    // PUT/DELETE express the desired state and are safe to retry after an uncertain response.
    return value
      ? (await http.put<{ data: FavoriteState }>(favoritePath(id))).data.data
      : (await http.delete<{ data: FavoriteState }>(favoritePath(id))).data.data
  },
  async favorites(page = 1): Promise<FavoritePage> {
    return (
      await http.get<{ data: FavoritePage }>('/me/competition-favorites', {
        params: { page, size: 20 },
      })
    ).data.data
  },
}
