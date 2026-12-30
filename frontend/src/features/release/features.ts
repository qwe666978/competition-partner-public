import { ref } from 'vue'
import { http } from '../../api/http'

// Fail closed until the running backend explicitly enables the module.
export const esportsEnabled = ref(false)
export async function loadFeatures(): Promise<void> {
  try {
    const response = await http.get<{
      data: { esportsEnabled: boolean }
    }>('/features')
    esportsEnabled.value = response.data.data.esportsEnabled === true
  } catch {
    esportsEnabled.value = false
  }
}
export function isEsportsPath(path: string): boolean {
  return /\/(?:matching-games|personal-game|game(?:s|-|\/|$))/.test(path)
}
