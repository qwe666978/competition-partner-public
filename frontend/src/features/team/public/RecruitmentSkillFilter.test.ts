import { beforeEach, expect, it, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { createPinia } from 'pinia'
import Filter from './RecruitmentSkillFilter.vue'
import { skillCatalogApi } from './skillCatalogApi'
vi.mock('./skillCatalogApi', () => ({ skillCatalogApi: { list: vi.fn() } }))
const option = { id: '7', name: '<img>合成技能', domain: 'TECHNOLOGY', code: 'DEMO' }
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(skillCatalogApi.list).mockResolvedValue([option])
})
async function setup(modelValue = '') {
  const w = mount(Filter, { props: { modelValue }, global: { plugins: [createPinia()] } })
  await flushPromises()
  return w
}
it('loads public labels and emits string IDs without rendering HTML', async () => {
  const w = await setup()
  expect(w.text()).toContain('<img>合成技能')
  expect(w.find('img').exists()).toBe(false)
  await w.get('select').setValue('7')
  expect(w.emitted('update:modelValue')).toEqual([['7']])
  w.unmount()
})
it('keeps missing selected ID with explicit text and allows manual clearing', async () => {
  const w = await setup('9223372036854775807')
  expect(w.get('select').element).toHaveProperty('value', '9223372036854775807')
  expect(w.text()).toContain('可能已停用')
  await w.get('select').setValue('')
  expect(w.emitted('update:modelValue')).toEqual([['']])
  w.unmount()
})
it('failed reload hides stale options and preserves selection until successful retry', async () => {
  const w = await setup('7')
  vi.mocked(skillCatalogApi.list).mockRejectedValueOnce(new Error('offline'))
  await w.get('button').trigger('click')
  await flushPromises()
  expect(w.text()).toContain('技能字典暂不可用')
  expect(w.text()).not.toContain('<img>合成技能')
  expect(w.get('select').element).toHaveProperty('value', '7')
  await w.get('button').trigger('click')
  await flushPromises()
  expect(w.text()).toContain('<img>合成技能')
  expect(w.emitted('update:modelValue')).toBeUndefined()
  w.unmount()
})
it('empty catalog is explicit rather than fabricated options', async () => {
  vi.mocked(skillCatalogApi.list).mockResolvedValue([])
  const w = await setup()
  expect(w.text()).toContain('当前没有启用')
  expect(w.findAll('option')).toHaveLength(1)
  w.unmount()
})
it('disables selection during loading and ignores an unmounted response', async () => {
  let resolve!: (value: (typeof option)[]) => void
  vi.mocked(skillCatalogApi.list).mockReturnValueOnce(
    new Promise((done) => {
      resolve = done
    }),
  )
  const w = await setup('7')
  expect(w.get('select').attributes('disabled')).toBeDefined()
  expect(w.text()).toContain('正在读取')
  w.unmount()
  resolve([option])
  await flushPromises()
  expect(w.emitted('update:modelValue')).toBeUndefined()
})
