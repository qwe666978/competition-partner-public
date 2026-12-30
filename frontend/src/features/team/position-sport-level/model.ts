import { isSportRule, type SportItem } from '../sport/model'
import { validId } from '../../user/personal-sport/model'
export const modes = { UNKNOWN: '未填写', ANY: '不限水平', RANGE: '指定水平区间' }
export interface Level {
  index: number
  code: string
  name: string
}
export interface Choice {
  scaleId: string | null
  minimumIndex: number | null
  maximumIndex: number | null
  targetIndex: number | null
}
export interface Selection {
  scaleId: string
  scaleCode: string
  scaleName: string
  scaleEnabled: boolean
  minimum: Level
  maximum: Level
  target: Level | null
}
export interface Rule {
  mode: keyof typeof modes
  hardRequired: boolean
  sport: SportItem | null
  selection: Selection | null
}
export interface Update extends Choice {
  expectedVersion: number
  mode: Rule['mode']
  hardRequired: boolean
}
export interface Scale {
  id: string
  code: string
  name: string
  levels: Level[]
}
export const empty = (): Choice => ({
  scaleId: null,
  minimumIndex: null,
  maximumIndex: null,
  targetIndex: null,
})
export const choiceOf = (r: Rule): Choice =>
  r.selection
    ? {
        scaleId: r.selection.scaleId,
        minimumIndex: r.selection.minimum.index,
        maximumIndex: r.selection.maximum.index,
        targetIndex: r.selection.target?.index ?? null,
      }
    : empty()
const exact = (v: object, keys: string) => Object.keys(v).sort().join(',') === keys
const text = (v: unknown): v is string =>
  typeof v === 'string' &&
  !!v.trim() &&
  v.trim() === v &&
  v.length <= 60 &&
  !/[\p{Cc}\p{Cf}]/u.test(v)
const code = (v: unknown): v is string => typeof v === 'string' && /^[A-Z][A-Z0-9_]{1,39}$/.test(v)
export const isIndex = (v: unknown): v is number =>
  Number.isInteger(v) && (v as number) >= 0 && (v as number) <= 19
function isLevel(v: unknown): v is Level {
  if (!v || typeof v !== 'object') return false
  const l = v as Level
  return exact(l, 'code,index,name') && isIndex(l.index) && code(l.code) && text(l.name)
}
export function isScale(v: unknown): v is Scale {
  if (!v || typeof v !== 'object') return false
  const s = v as Scale
  return (
    exact(s, 'code,id,levels,name') &&
    validId(s.id) &&
    code(s.code) &&
    text(s.name) &&
    Array.isArray(s.levels) &&
    s.levels.length >= 2 &&
    s.levels.length <= 20 &&
    s.levels.every((l, i) => isLevel(l) && l.index === i) &&
    new Set(s.levels.map((l) => l.code)).size === s.levels.length
  )
}
export function isRule(v: unknown): v is Rule {
  if (!v || typeof v !== 'object') return false
  const r = v as Rule
  if (
    !exact(r, 'hardRequired,mode,selection,sport') ||
    !Object.hasOwn(modes, r.mode) ||
    typeof r.hardRequired !== 'boolean'
  )
    return false
  if (r.mode === 'UNKNOWN') return !r.hardRequired && r.sport === null && r.selection === null
  if (!isSportRule({ mode: 'SELECTED', sport: r.sport })) return false
  if (r.mode === 'ANY') return !r.hardRequired && r.selection === null
  const s = r.selection
  return (
    !!s &&
    exact(s, 'maximum,minimum,scaleCode,scaleEnabled,scaleId,scaleName,target') &&
    validId(s.scaleId) &&
    code(s.scaleCode) &&
    text(s.scaleName) &&
    typeof s.scaleEnabled === 'boolean' &&
    isLevel(s.minimum) &&
    isLevel(s.maximum) &&
    s.minimum.index <= s.maximum.index &&
    (s.target === null ||
      (isLevel(s.target) && s.target.index >= s.minimum.index && s.target.index <= s.maximum.index))
  )
}
export const isSnapshot = (v: unknown): v is Rule =>
  isRule(v) &&
  (v.mode === 'UNKNOWN' ||
    (v.sport?.enabled === true && (v.selection === null || v.selection.scaleEnabled)))
export function updateBody(
  version: number,
  mode: Rule['mode'],
  hard: boolean,
  choice: Choice,
): Update {
  if (
    !Number.isSafeInteger(version) ||
    version < 1 ||
    version >= Number.MAX_SAFE_INTEGER ||
    !Object.hasOwn(modes, mode) ||
    typeof hard !== 'boolean' ||
    !choice
  )
    throw Error('请核对团队版本及水平要求。')
  if (
    mode === 'RANGE'
      ? !validId(choice.scaleId) ||
        !isIndex(choice.minimumIndex) ||
        !isIndex(choice.maximumIndex) ||
        choice.minimumIndex > choice.maximumIndex ||
        (choice.targetIndex !== null &&
          (!isIndex(choice.targetIndex) ||
            choice.targetIndex < choice.minimumIndex ||
            choice.targetIndex > choice.maximumIndex))
      : hard ||
        [choice.scaleId, choice.minimumIndex, choice.maximumIndex, choice.targetIndex].some(
          (v) => v !== null,
        )
  )
    throw Error('请选择确切量表、有效闭区间及区间内目标。')
  return {
    expectedVersion: version,
    mode,
    hardRequired: hard,
    scaleId: choice.scaleId,
    minimumIndex: choice.minimumIndex,
    maximumIndex: choice.maximumIndex,
    targetIndex: choice.targetIndex,
  }
}
