import { it, expect } from 'vitest'
import { canSubmit, updateBody, toChoice, type LocationPreference } from './model'
const p: LocationPreference = {
  version: 1,
  mode: 'SELECTED_CITIES',
  cities: [{ id: '2', regionName: '合成', cityName: '合成' }],
  unavailableCityIds: ['2'],
  useForMatching: true,
  displaySummary: true,
}
it('only unchanged content and reduced grants bypass unavailable cities', () => {
  const c = toChoice(p)
  expect(canSubmit(p, c)).toBe(false)
  c.displaySummary = false
  expect(canSubmit(p, c)).toBe(true)
  c.useForMatching = false
  expect(canSubmit(p, c)).toBe(true)
  c.cityIds = ['2', '3']
  expect(canSubmit(p, c)).toBe(false)
})
it('clearing mode does not send hidden selections', () => {
  const c = toChoice(p)
  c.mode = 'UNKNOWN'
  expect(updateBody(1, c).cityIds).toEqual([])
  expect(p.cities).toHaveLength(1)
})
it.each(
  [[], ['2', '2'], ['0'], ['01'], ['9223372036854775808'], ['1', '2', '3', '4', '5', '6']].map(
    (ids) => ({ ids }),
  ),
)('invalid selected IDs fail %j', ({ ids }) => {
  expect(() =>
    updateBody(1, {
      mode: 'SELECTED_CITIES',
      cityIds: ids,
      useForMatching: false,
      displaySummary: false,
    }),
  ).toThrow()
})
