import { describe, expect, it, vi } from 'vitest'
import { AxiosError, AxiosHeaders } from 'axios'

describe('HTTP security boundary', () => {
  it('fetches CSRF before a write and uses the server-provided header', async () => {
    vi.resetModules()
    const { http } = await import('./http')
    const calls: { url?: string; token?: string }[] = []
    http.defaults.adapter = async (config) => {
      calls.push({
        url: config.url,
        token: config.headers.get('X-CSRF-TOKEN') as string | undefined,
      })
      return {
        data:
          config.url === '/auth/csrf'
            ? { data: { token: 'test-csrf-value', headerName: 'X-CSRF-TOKEN' } }
            : { data: {} },
        status: 200,
        statusText: 'OK',
        headers: new AxiosHeaders(),
        config,
      }
    }
    await http.post('/auth/login', { email: 'test@example.test', password: 'test-password-123' })
    expect(calls).toEqual([
      { url: '/auth/csrf', token: undefined },
      { url: '/auth/login', token: 'test-csrf-value' },
    ])
    expect(http.defaults.withCredentials).toBe(true)
    expect(localStorage.length).toBe(0)
  })
  it('preserves actionable conflict errors without retrying a write automatically', async () => {
    vi.resetModules()
    const { http } = await import('./http')
    let writes = 0
    http.defaults.adapter = async (config) => {
      const headers = new AxiosHeaders()
      if (config.url === '/auth/csrf')
        return {
          data: { data: { token: 'token', headerName: 'X-CSRF-TOKEN' } },
          status: 200,
          statusText: 'OK',
          headers,
          config,
        }
      writes++
      throw new AxiosError('Conflict', 'ERR_BAD_REQUEST', config, undefined, {
        data: { code: 'VERSION_CONFLICT', message: '资料已更新', requestId: 'test-request' },
        status: 409,
        statusText: 'Conflict',
        headers,
        config,
      })
    }
    await expect(http.patch('/me', { expectedVersion: 0 })).rejects.toMatchObject({
      status: 409,
      details: { code: 'VERSION_CONFLICT', requestId: 'test-request' },
    })
    expect(writes).toBe(1)
  })
  it('ignores a late CSRF read from the cleared authentication state', async () => {
    vi.resetModules()
    const { http, refreshCsrf, clearCsrf } = await import('./http')
    let resolveOld!: () => void
    let reads = 0
    let writeToken: unknown
    http.defaults.adapter = async (config) => {
      if (config.url === '/auth/csrf') {
        reads++
        const response = {
          data: {
            data: { token: reads === 1 ? 'old-token' : 'new-token', headerName: 'X-CSRF-TOKEN' },
          },
          status: 200,
          statusText: 'OK',
          headers: new AxiosHeaders(),
          config,
        }
        if (reads === 1)
          return new Promise<typeof response>((done) => {
            resolveOld = () => done(response)
          })
        return response
      }
      writeToken = config.headers.get('X-CSRF-TOKEN')
      return {
        data: {},
        status: 204,
        statusText: 'No Content',
        headers: new AxiosHeaders(),
        config,
      }
    }
    const pending = refreshCsrf()
    await vi.waitFor(() => expect(reads).toBe(1))
    clearCsrf()
    await refreshCsrf()
    resolveOld()
    await pending
    await http.post('/me/password', {})
    expect(writeToken).toBe('new-token')
    expect(reads).toBe(2)
  })
})
