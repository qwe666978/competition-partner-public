import { afterEach, describe, expect, it, vi } from 'vitest'
import { clipboard } from './copy'
afterEach(() => vi.unstubAllGlobals())
describe('browser clipboard adapter', () => {
  it('writes only the provided address', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined)
    vi.stubGlobal('navigator', { clipboard: { writeText } })
    await clipboard.write('https://example.org/a?q=1#x')
    expect(writeText).toHaveBeenCalledExactlyOnceWith('https://example.org/a?q=1#x')
  })
  it('rejects unavailable browser support without fetching or navigation', async () => {
    vi.stubGlobal('navigator', {})
    await expect(clipboard.write('https://example.org/a')).rejects.toThrow('不支持复制')
  })
  it('propagates permission denial for the manual fallback', async () => {
    vi.stubGlobal('navigator', {
      clipboard: { writeText: vi.fn().mockRejectedValue(new Error('denied')) },
    })
    await expect(clipboard.write('https://example.org/a')).rejects.toThrow('denied')
  })
})
