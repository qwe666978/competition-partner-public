import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import Snapshot from './PositionLocationSnapshot.vue'
import { hasPositionLocation, isLocationRequirement } from './model'
const city = { id: '4', regionName: '合成地区', cityName: '<img src=x onerror=alert(1)>' }
describe('frozen location', () => {
  it.each(['UNKNOWN', 'ANY_CITY', 'SELECTED_CITIES'])('renders distinct %s as text', (mode) => {
    const requirement = { mode, cities: mode === 'SELECTED_CITIES' ? [city] : [] }
    expect(isLocationRequirement(requirement)).toBe(true)
    const wrapper = mount(Snapshot, { props: { requirement } })
    expect(wrapper.text()).toContain(
      mode === 'UNKNOWN' ? '未填写' : mode === 'ANY_CITY' ? '不限城市' : '限定城市',
    )
    expect(wrapper.find('img').exists()).toBe(false)
    if (mode === 'SELECTED_CITIES') expect(wrapper.text()).toContain(city.cityName)
    expect(wrapper.text()).toContain('不限制当前申请或入队')
  })
  it.each([
    undefined,
    null,
    {},
    { mode: 'ALL', cities: [] },
    { mode: 'UNKNOWN', cities: [city] },
    { mode: 'ANY_CITY', cities: [city] },
    { mode: 'SELECTED_CITIES', cities: [] },
    { mode: 'SELECTED_CITIES', cities: [city, city] },
    { mode: 'SELECTED_CITIES', cities: [{ ...city, id: 4 }] },
    { mode: 'SELECTED_CITIES', cities: [{ ...city, id: '01' }] },
    { mode: 'SELECTED_CITIES', cities: [{ ...city, id: '9223372036854775808' }] },
    { mode: 'SELECTED_CITIES', cities: [{ ...city, cityName: '' }] },
    { mode: 'SELECTED_CITIES', cities: [{ ...city, privateEvidence: 'forbidden' }] },
  ])('fails closed for malformed rule %j', (requirement) => {
    expect(isLocationRequirement(requirement)).toBe(false)
    expect(hasPositionLocation([{ locationRequirement: requirement }])).toBe(false)
    const wrapper = mount(Snapshot, { props: { requirement } })
    expect(wrapper.get('[role=alert]').text()).toContain('不能按未填写或不限城市处理')
    expect(wrapper.text()).not.toContain('forbidden')
  })
  it('validates every position and maximum 5 cities', () => {
    const rule = {
      mode: 'SELECTED_CITIES',
      cities: Array.from({ length: 5 }, (_, i) => ({ ...city, id: String(i + 1) })),
    }
    expect(hasPositionLocation([{ locationRequirement: rule }])).toBe(true)
    expect(isLocationRequirement({ ...rule, cities: [...rule.cities, { ...city, id: '6' }] })).toBe(
      false,
    )
    expect(hasPositionLocation([])).toBe(false)
    expect(hasPositionLocation([{ locationRequirement: rule }, {}])).toBe(false)
  })
})
