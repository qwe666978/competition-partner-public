import axios, { AxiosError } from 'axios'

export interface ApiErrorBody {
  code: string
  message: string
  fieldErrors?: Record<string, string>
  requestId?: string
}

export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly details: ApiErrorBody,
  ) {
    super(details.message)
    this.name = 'ApiError'
  }
}

export const http = axios.create({
  baseURL: '/api/v1',
  withCredentials: true,
  timeout: 15000,
  headers: { Accept: 'application/json' },
})

// CSRF token only lives in memory. Authentication stays in the HttpOnly session cookie.
let csrf: { token: string; headerName: string } | undefined
let csrfRequest: Promise<void> | undefined
let csrfGeneration = 0

export function clearCsrf(): void {
  csrf = undefined
  csrfRequest = undefined
  csrfGeneration++
}

export async function refreshCsrf(): Promise<void> {
  csrf = undefined
  if (!csrfRequest) {
    const generation = csrfGeneration
    const request = http
      .get<{ data: { token: string; headerName: string } }>('/auth/csrf')
      .then(({ data }) => {
        if (generation === csrfGeneration) csrf = data.data
      })
      .finally(() => {
        if (csrfRequest === request) csrfRequest = undefined
      })
    csrfRequest = request
  }
  await csrfRequest
}

http.interceptors.request.use(async (config) => {
  const method = config.method?.toUpperCase() ?? 'GET'
  if (!['GET', 'HEAD', 'OPTIONS'].includes(method)) {
    if (!csrf) await refreshCsrf()
    if (csrf) config.headers.set(csrf.headerName, csrf.token)
  }
  return config
})

http.interceptors.response.use(undefined, (error: AxiosError<Partial<ApiErrorBody>>) => {
  const status = error.response?.status ?? 0
  const body = error.response?.data
  // Do not replay a write. A later user retry obtains a fresh token after session expiry.
  if (status === 401 || status === 403) clearCsrf()
  return Promise.reject(
    new ApiError(status, {
      code: typeof body?.code === 'string' ? body.code : 'NETWORK_ERROR',
      message:
        typeof body?.message === 'string'
          ? body.message
          : status === 0
            ? '暂时无法连接服务，请确认后端已启动后重试。'
            : '请求未能完成，请稍后重试。',
      fieldErrors: body?.fieldErrors,
      requestId: body?.requestId,
    }),
  )
})

export function errorMessage(error: unknown): string {
  return error instanceof ApiError ? error.message : '操作未能完成，请重试。'
}
