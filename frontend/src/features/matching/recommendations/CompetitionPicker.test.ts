import { mount, flushPromises } from '@vue/test-utils'
import { beforeEach, expect, it, vi } from 'vitest'
import { discoveryApi } from '../../competition/discovery/api'
import type { DiscoveryPage, PublicItem } from '../../competition/discovery/types'
import { moderationApi } from '../../competition/moderation/api'
import { source } from '../../team/recruitment/testFixtures'
import { esportsEnabled } from '../../release/features'
import CompetitionPicker from './CompetitionPicker.vue'

vi.mock('../../competition/discovery/api', () => ({ discoveryApi: { list: vi.fn() } }))
vi.mock('../../competition/moderation/api', () => ({ moderationApi: { publicDetail: vi.fn() } }))

const team = {
  id: '21',
  categoryCode: 'SPORTS',
  entryMode: 'TEAM',
  title: '合成长标题'.repeat(12),
  editionName: '第八届',
  scopeName: '合成团体混合双打',
} as PublicItem
function list(items: PublicItem[] = [team], page = 1, total = items.length): DiscoveryPage {
  return { items, page, total, size: 10, evaluatedAt: '2026-12-26T00:00:00Z' }
}
beforeEach(() => {
  vi.resetAllMocks()
  esportsEnabled.value = false
  vi.mocked(discoveryApi.list).mockResolvedValue(list())
})

async function show(selected = '') {
  const w = mount(CompetitionPicker, {
    props: { disabled: false, selected },
    attachTo: document.body,
  })
  await w.get('.picker-toggle').trigger('click')
  await flushPromises()
  return w
}

it('展开后输入框可直接打字，完整标题、赛道、类别各自排版，Esc 返回触发按钮', async () => {
  const w = await show()
  expect(w.get('.picker-toggle').attributes('aria-expanded')).toBe('true')
  expect(w.get('.picker-toggle').attributes('aria-controls')).toBe(
    w.get('.picker-results').attributes('id'),
  )
  expect(document.activeElement).toBe(w.get('input').element)
  expect(w.get('.picker-option strong').text()).toBe(team.title)
  expect(w.get('.picker-scope').text()).toBe('第八届 · 合成团体混合双打')
  expect(w.get('.picker-category').text()).toBe('体育竞技')
  await w.get('.picker-option').trigger('keydown', { key: 'Escape' })
  expect(w.find('.picker-results').exists()).toBe(false)
  expect(w.get('.picker-toggle').attributes('aria-expanded')).toBe('false')
  expect(document.activeElement).toBe(w.get('.picker-toggle').element)
  expect(w.emitted('choose')).toBeUndefined()
  w.unmount()
})

it('换关键词后翻页从第一页开始，不能带着上一组的页号查询', async () => {
  const api = vi.mocked(discoveryApi.list)
  api.mockResolvedValueOnce(list([team], 1, 24)).mockResolvedValueOnce(list([team], 2, 24))
  const w = await show()
  await w.get('.picker-pages button').trigger('click')
  await flushPromises()
  expect(api).toHaveBeenLastCalledWith(expect.objectContaining({ page: 2, q: '' }), 10)
  expect(w.get('form [role="status"]').text()).toContain('第 2 页')
  await w.get('input').setValue('  团体  ')
  await w.get('.picker-pages button:last-child').trigger('click')
  await flushPromises()
  expect(api).toHaveBeenLastCalledWith(
    expect.objectContaining({ page: 1, q: '团体', entryMode: 'TEAM' }),
    10,
  )
  expect(w.find('.picker-pages').exists()).toBe(false)
  expect(w.get('form [role="status"]').text()).toContain('第 1 页')
  w.unmount()
})

it('清空旧结果，失败可重试，空页仍能继续查，选择后保留实际赛事与领域', async () => {
  const api = vi.mocked(discoveryApi.list)
  api
    .mockRejectedValueOnce(new Error('test-only'))
    .mockResolvedValueOnce(list([], 1, 12))
    .mockResolvedValueOnce(list([team], 2, 12))
  const w = await show()
  expect(w.get('[role="alert"]').text()).toContain('重新搜索')
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.find('[role="alert"]').exists()).toBe(false)
  expect(w.get('p[role="status"]').text()).toContain('本页没有')
  await w.get('.picker-pages button').trigger('click')
  await flushPromises()
  expect(w.get('.picker-pages button').text()).toBe('上一页赛事')
  await w.get('.picker-option').trigger('click')
  expect(w.emitted('choose')).toEqual([['21', 'SPORTS']])
  expect(w.find('form').exists()).toBe(false)
  w.unmount()
})

it('关闭后重新打开时忽略上一次的迟到响应，不覆盖本次结果', async () => {
  let release!: (v: DiscoveryPage) => void
  vi.mocked(discoveryApi.list).mockReturnValueOnce(
    new Promise((resolve) => {
      release = resolve
    }),
  )
  const w = await show()
  expect(w.get('[role="status"]').text()).toContain('正在查找')
  await w.get('input').trigger('keydown', { key: 'Escape' })
  await w.get('.picker-toggle').trigger('click')
  await flushPromises()
  release(list([{ ...team, id: '12', title: '上次的结果' }]))
  await flushPromises()
  expect(w.get('.picker-option strong').text()).toBe(team.title)
  w.unmount()
})

it('已选赛道标记唯一，详情不可用仍可清除，忙碌时不能误选', async () => {
  vi.mocked(moderationApi.publicDetail)
    .mockResolvedValueOnce(source)
    .mockRejectedValueOnce(new Error('gone'))
  const w = await show('21')
  expect(w.get('.picker-option').attributes('aria-current')).toBe('true')
  await w.setProps({ disabled: true })
  expect(w.get('.picker-option').attributes('disabled')).toBeDefined()
  await w.get('.picker-option').trigger('click')
  expect(w.emitted('choose')).toBeUndefined()
  await w.setProps({ selected: '22', disabled: false })
  await flushPromises()
  expect(w.find('.picker-results').exists()).toBe(false)
  expect(w.get('.picker-toggle').text()).toBe('已限定赛道，重新选择')
  await w.get('.picker-actions button:last-child').trigger('click')
  expect(w.emitted('choose')).toEqual([['', '']])
  w.unmount()
})
