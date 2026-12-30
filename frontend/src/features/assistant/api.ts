import { http } from '../../api/http'

export interface Turn {
  role: 'user' | 'assistant'
  content: string
}
export interface Source {
  title: string
  path: string
}
export interface AssistantStatus {
  eligible: boolean
  configured: boolean
  reason: string
  remainingMicros: number
  priceValidUntil?: string
  priceExpiringSoon?: boolean
  disclosureVersion: string
  disclosure: string
}
export interface AssistantAnswer {
  operationKey: string
  text: string
  sources: Source[]
}
export const assistantApi = {
  async status(signal?: AbortSignal): Promise<AssistantStatus> {
    return (await http.get<{ data: AssistantStatus }>('/assistant/status', { signal })).data.data
  },
  async ask(
    question: string,
    history: Turn[],
    operationKey: string,
    signal: AbortSignal,
  ): Promise<AssistantAnswer> {
    return (
      await http.post<{ data: AssistantAnswer }>(
        '/assistant/messages',
        {
          question,
          history,
          operationKey,
          externalProcessingConfirmed: true,
        },
        { signal, timeout: 55000 },
      )
    ).data.data
  },
}
