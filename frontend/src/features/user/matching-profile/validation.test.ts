import { describe, expect, it } from 'vitest'
import { toForm, validateMatchingProfile } from './validation'
import type { EditableAvailability, MatchingProfileForm } from './types'
const slot = (
  startMinute: number,
  endMinute: number,
  validFrom: string | null = null,
  validTo: string | null = null,
): EditableAvailability => ({ weekday: 1, startMinute, endMinute, validFrom, validTo })
const form = (availability: EditableAvailability[] = []): MatchingProfileForm => ({
  expectedVersion: 0,
  timeZone: 'Asia/Shanghai',
  cooperationMode: null,
  goals: [],
  cooperationPreferences: [],
  skills: [],
  availability,
})

describe('matching profile form boundaries', () => {
  it('allows empty data and adjacent slots without pretending they describe a full profile', () => {
    expect(validateMatchingProfile(form())).toEqual([])
    expect(validateMatchingProfile(form([slot(1080, 1140), slot(1140, 1200)]))).toEqual([])
  })
  it('does not falsely reject intersecting date periods that share no occurrence of the weekday', () => {
    expect(
      validateMatchingProfile(
        form([slot(1080, 1200, null, '2026-11-05'), slot(1080, 1200, '2026-11-06', null)]),
      ),
    ).toEqual([])
    // Both rows contain a Monday, but their shared Tuesday–Thursday contains none.
    expect(
      validateMatchingProfile(
        form([
          slot(1080, 1200, '2026-11-02', '2026-11-05'),
          slot(1080, 1200, '2026-11-03', '2026-11-09'),
        ]),
      ),
    ).toEqual([])
  })
  it('requires cross-day times to be split, and accepts a 24:00 end', () => {
    expect(validateMatchingProfile(form([slot(1380, 60)]))[0]).toContain('跨日')
    expect(validateMatchingProfile(form([slot(1380, 1440)]))).toEqual([])
    expect(
      validateMatchingProfile(form([slot(1000, 1100, '2026-11-10', '2026-11-01')]))[0],
    ).toContain('日期')
  })
  it('rejects unknown timezone and duplicate or incomplete skill rows', () => {
    const input = form()
    input.timeZone = 'Invalid/Zone'
    input.skills = [
      { skillId: '1', level: 1 },
      { skillId: '1', level: 2 },
      { skillId: '', level: 1 },
    ]
    expect(validateMatchingProfile(input).join(' ')).toContain('时区')
    expect(validateMatchingProfile(input).join(' ')).toContain('一次')
    expect(validateMatchingProfile(input).join(' ')).toContain('未填写')
  })
  it('keeps the concurrency version and copies editable fields without server evidence metadata', () => {
    const input = {
      version: 5,
      timeZone: 'Asia/Shanghai',
      cooperationMode: null,
      goals: [],
      cooperationPreferences: [],
      availability: [],
      skills: [
        {
          skillId: '9007199254740993',
          level: 2,
          name: '测试技能',
          code: 'TEST',
          domain: 'TEST',
          source: 'SELF_REPORTED' as const,
        },
      ],
    }
    const output = toForm(input)
    expect(output.expectedVersion).toBe(5)
    expect(output.skills).toEqual([{ skillId: '9007199254740993', level: 2 }])
    output.skills[0]!.level = 4
    expect(input.skills[0]!.level).toBe(2)
  })
})
