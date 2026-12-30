import { describe, expect, it, vi } from 'vitest'
import { outboundNavigation } from './navigation'

describe('outgoing window isolation', () => {
  it('removes a pre-existing opener before attempting navigation', () => {
    const sequence: string[] = []
    let source: unknown = { name: 'window-that-opened-this-page' }
    const browser = {
      get opener() {
        return source
      },
      set opener(value: unknown) {
        sequence.push('clear opener')
        source = value
      },
      location: {
        assign: vi.fn((url: string | URL) => {
          expect(source).toBeNull()
          sequence.push('navigate')
          expect(url).toBe('https://example.com/reviewed-link')
        }),
      },
    }
    outboundNavigation.open('https://example.com/reviewed-link', browser)
    expect(sequence).toEqual(['clear opener', 'navigate'])
    expect(browser.location.assign).toHaveBeenCalledTimes(1)
  })
  it('does not navigate if the browser rejects clearing the opener', () => {
    const assign = vi.fn()
    const browser = {
      get opener() {
        return { name: 'source-window' }
      },
      set opener(value: unknown) {
        if (value === null) throw new Error('Read-only opener')
      },
      location: { assign },
    }
    expect(() => outboundNavigation.open('https://example.com/reviewed-link', browser)).toThrow(
      '已停止离站',
    )
    expect(assign).not.toHaveBeenCalled()
  })
  it('fails closed if a setter silently retains the opener association', () => {
    const assign = vi.fn()
    const source = { name: 'source-window' }
    const browser = {
      get opener() {
        return source
      },
      set opener(value: unknown) {
        if (value !== null) throw new Error('Unexpected test input')
      },
      location: { assign },
    }
    expect(() => outboundNavigation.open('https://example.com/reviewed-link', browser)).toThrow(
      '已停止离站',
    )
    expect(assign).not.toHaveBeenCalled()
  })
})
