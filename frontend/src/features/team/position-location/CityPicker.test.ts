import { it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import Picker from './CityPicker.vue'
import { cityPage } from './cities'
vi.mock('./cities', () => ({ cityPage: vi.fn() }))
const cities = Array.from({ length: 5 }, (_, i) => ({
  id: String(i + 1),
  regionName: '合成地区',
  cityName: '合成城市' + i,
}))
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(cityPage).mockResolvedValue({ items: cities, total: 21 })
})
const props = { modelValue: [], known: [], unavailable: [], disabled: false }
it('queries explicitly and supports pages and selections', async () => {
  const w = mount(Picker, { props })
  expect(cityPage).not.toHaveBeenCalled()
  await w
    .findAll('button')
    .find((b) => b.text() === '查询城市')!
    .trigger('click')
  await flushPromises()
  expect(cityPage).toHaveBeenCalledWith('', 1)
  await w.get('input[type=checkbox]').setValue(true)
  expect(w.emitted('update:modelValue')![0]).toEqual([['1']])
  await w
    .findAll('button')
    .find((b) => b.text() === '下一页城市')!
    .trigger('click')
  await flushPromises()
  expect(cityPage).toHaveBeenLastCalledWith('', 2)
  w.unmount()
})
it('limits new selections and lets disabled old choices be removed', async () => {
  const w = mount(Picker, {
    props: { ...props, modelValue: cities.map((c) => c.id), known: cities, unavailable: ['1'] },
  })
  await w
    .findAll('button')
    .find((b) => b.text() === '查询城市')!
    .trigger('click')
  await flushPromises()
  expect(w.text()).toContain('已停用，须移除')
  await w
    .findAll('button')
    .find((b) => b.text().startsWith('移除'))!
    .trigger('click')
  expect(w.emitted('update:modelValue')![0]).toEqual([['2', '3', '4', '5']])
  w.unmount()
})
it('failure is distinct from empty data', async () => {
  vi.mocked(cityPage).mockRejectedValue(new Error('failure'))
  const w = mount(Picker, { props })
  await w.findAll('button')[0]!.trigger('click')
  await flushPromises()
  expect(w.find('[role=alert]').exists()).toBe(true)
  expect(w.text()).not.toContain('没有可选城市')
  w.unmount()
})
it('late responses cannot restore an obsolete search', async () => {
  let resolve!: (v: { items: typeof cities; total: number }) => void
  vi.mocked(cityPage).mockImplementation(
    () =>
      new Promise((r) => {
        resolve = r
      }),
  )
  const w = mount(Picker, { props })
  await w.findAll('button')[0]!.trigger('click')
  await w.get('input').setValue('新查询')
  resolve({ items: cities, total: 5 })
  await flushPromises()
  expect(w.find('input[type=checkbox]').exists()).toBe(false)
  w.unmount()
})
