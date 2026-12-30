import { describe, expect, it } from 'vitest'
import { emailError, passwordError, passwordHint, passwordMinimum } from './validation'

describe('registration validation', () => {
  it.each(['834705', 'abcdef', '!@#$%^', 'x5_7+b', '甲乙丙丁戊己'])(
    'accepts six characters without requiring different character types (%#)',
    (password) => expect(passwordError(password)).toBe(''),
  )
  it('shows the same minimum as the validator and keeps longer passwords valid', () => {
    expect(passwordMinimum).toBe('至少 6 个字符')
    expect(passwordHint).toContain(passwordMinimum)
    expect(passwordError('short')).toContain(passwordMinimum)
    expect(passwordError('      ')).toContain('空白')
    expect(passwordError('test-password-123')).toBe('')
  })
  it('checks the UTF-8 byte ceiling used by BCrypt', () => {
    expect(passwordError('中'.repeat(25))).toContain('72')
    expect(passwordError('中'.repeat(24))).toBe('')
    expect(passwordError('x'.repeat(73))).toContain('72')
  })
  it('counts Unicode code points rather than UTF-16 halves', () => {
    expect(passwordError('😀'.repeat(5))).toContain('6')
    expect(passwordError('😀'.repeat(6))).toBe('')
  })
  it('requires a valid email without whitespace', () => {
    expect(emailError('person@example.com')).toBe('')
    expect(emailError('person@')).not.toBe('')
    expect(emailError(' person@example.com')).not.toBe('')
  })
})
