import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import { ApiError } from '../../../api/http'
import { positionLevelApi as api } from './api'

import { context as base, sport } from '../sport/testFixtures'
const context = {
  ...base,
  parentVersion: 1,
  parentSport: sport,
  draft: {
    teamId: '11',
    teamVersion: 1,
    reviewStatus: 'DRAFT',
    lifecycle: 'ACTIVE',
    positionId: '9',
    positionCode: 'DEV',
    title: '合成位置岗位',
    draftEnabled: true,
    sportLevelRequirement: {
      mode: 'UNKNOWN' as const,
      hardRequired: false,
      sport: null,
      selection: null,
    },
  },
}
import Page from './PositionSportLevelPage.vue'
vi.mock('./api', () => ({
  positionLevelApi: { context: vi.fn(), save: vi.fn(), available: vi.fn() },
}))
const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(api.context).mockResolvedValue(structuredClone(context))
  vi.mocked(api.save).mockResolvedValue({ id: '11', version: 2, lifecycle: 'ACTIVE' })
})
afterEach(() => wrappers.splice(0).forEach((w) => w.unmount()))
async function setup(guest = false) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (!guest)
    session.user = {
      id: '1',
      email: 'synthetic@example.invalid',
      nickname: '合成',
      school: null,
      major: null,
      cityCode: null,
      bio: null,
      background: null,
      visibility: 'PRIVATE',
      discoverable: false,
      version: 0,
      emailVerified: false,
      roles: ['USER'],
    }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/test/:id/:code', component: Page },
      { path: '/:pathMatch(.*)*', component: { template: '<p>其他页</p>' } },
    ],
  })
  await router.push('/test/11/DEV')
  const w = mount({ template: '<RouterView />' }, { global: { plugins: [pinia, router] } })
  wrappers.push(w)
  await flushPromises()
  return { w, session, router }
}

const button = (w: VueWrapper, name: string) => w.findAll('button').find((b) => b.text() === name)!
async function submit(w: VueWrapper) {
  await w.get('form').trigger('submit')
  await flushPromises()
}
async function choose(w: VueWrapper) {
  await w.get('#position-sport-level-mode').setValue('ANY')
  await w.get('#position-sport-level-confirm').setValue(true)
}
const available = {
  teamId: '11',
  teamVersion: 1,
  positionId: '9',
  positionCode: 'DEV',
  sportId: '8',
  scale: {
    id: '20',
    code: 'SYNTH_SCALE',
    name: '合成二十级量表',
    levels: Array.from({ length: 20 }, (_, index) => ({
      index,
      code: 'L_' + index,
      name: '合成等级' + index,
    })),
  },
}
async function loadScale(w: VueWrapper) {
  vi.mocked(api.available).mockResolvedValue(structuredClone(available))
  await w.get('#position-sport-level-mode').setValue('RANGE')
  await button(w, '读取当前可用量表').trigger('click')
  await flushPromises()
}
it('读取量表不自动采用，不默认最低等级', async () => {
  const { w } = await setup()
  await loadScale(w)
  expect(w.text()).toContain('尚未选择')
  expect(w.get('#position-sport-level-min').element).toHaveProperty('disabled', true)
  await button(w, '采用已读取量表').trigger('click')
  expect(w.get('#position-sport-level-min').element).toHaveProperty('selectedIndex', 0)
  expect(api.save).not.toHaveBeenCalled()
})
it('明确0至19及目标后才允许确认保存', async () => {
  const { w } = await setup()
  await loadScale(w)
  await button(w, '采用已读取量表').trigger('click')
  await w.get('#position-sport-level-min').setValue(0)
  await w.get('#position-sport-level-max').setValue(19)
  await w.get('#position-sport-level-target').setValue(10)
  await submit(w)
  expect(api.save).not.toHaveBeenCalled()
  await w.get('#position-sport-level-confirm').setValue(true)
  await submit(w)
  expect(api.save).toHaveBeenCalledWith(
    '11',
    'DEV',
    {
      expectedVersion: 1,
      mode: 'RANGE',
      hardRequired: false,
      scaleId: '20',
      minimumIndex: 0,
      maximumIndex: 19,
      targetIndex: 10,
    },
    expect.any(String),
  )
})
it('目标超出区间不能保存', async () => {
  const { w } = await setup()
  await loadScale(w)
  await button(w, '采用已读取量表').trigger('click')
  await w.get('#position-sport-level-min').setValue(3)
  await w.get('#position-sport-level-max').setValue(4)
  await w.get('#position-sport-level-target').setValue(10)
  expect(w.get('#position-sport-level-confirm').element).toHaveProperty('disabled', true)
  await submit(w)
  expect(api.save).not.toHaveBeenCalled()
})
it('量表读取失败不能显示为没有启用量表', async () => {
  const { w } = await setup()
  await w.get('#position-sport-level-mode').setValue('RANGE')
  vi.mocked(api.available).mockRejectedValueOnce(new Error('读取失败'))
  await button(w, '读取当前可用量表').trigger('click')
  await flushPromises()
  expect(w.text()).toContain('操作未能完成，请重试。')
  expect(w.text()).not.toContain('当前没有启用量表')
})
it('量表版本不一致必须重读且不能保存', async () => {
  const { w } = await setup()
  await w.get('#position-sport-level-mode').setValue('RANGE')
  vi.mocked(api.available).mockResolvedValueOnce({ ...available, teamVersion: 2 })
  await button(w, '读取当前可用量表').trigger('click')
  await flushPromises()
  expect(w.text()).toContain('量表和团队版本不一致')
  expect(button(w, '保存岗位水平').attributes('disabled')).toBeDefined()
})
it('身份变化丢弃迟到量表，不泄露旧表单', async () => {
  const { w, session } = await setup()
  await w.get('#position-sport-level-mode').setValue('RANGE')
  let finish!: (v: typeof available) => void
  vi.mocked(api.available).mockImplementationOnce(() => new Promise((r) => (finish = r)))
  await button(w, '读取当前可用量表').trigger('click')
  session.user = null
  await flushPromises()
  finish(available)
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('合成二十级量表')
})
it('脏输入离开需要确认，取消保留选择', async () => {
  const { w, router } = await setup()
  await w.get('#position-sport-level-mode').setValue('ANY')
  const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false)
  await router.push('/elsewhere')
  expect(router.currentRoute.value.path).toBe('/test/11/DEV')
  expect(confirm).toHaveBeenCalled()
  confirm.mockRestore()
})
it('游客不读取私有草稿或出现编辑表单', async () => {
  const { w } = await setup(true)
  expect(api.context).not.toHaveBeenCalled()
  expect(w.find('form').exists()).toBe(false)
})
it('保存明确确认且只向当前岗位发送要求', async () => {
  const { w } = await setup()
  await w.get('#position-sport-level-mode').setValue('ANY')
  await submit(w)
  expect(api.save).not.toHaveBeenCalled()
  await w.get('#position-sport-level-confirm').setValue(true)
  await submit(w)
  expect(api.save).toHaveBeenCalledWith(
    '11',
    'DEV',
    {
      expectedVersion: 1,
      mode: 'ANY',
      hardRequired: false,
      scaleId: null,
      minimumIndex: null,
      maximumIndex: null,
      targetIndex: null,
    },
    expect.any(String),
  )
})
it('模式变更清除选择并重置确认', async () => {
  const { w } = await setup()
  await choose(w)
  await w.get('#position-sport-level-mode').setValue('RANGE')
  expect(w.get('#position-sport-level-confirm').element).toHaveProperty('checked', false)
  await submit(w)
  expect(api.save).not.toHaveBeenCalled()
})
it.each([409, 429])('冲突或限流%s保留选择并阻止重复写', async (status) => {
  vi.mocked(api.save).mockRejectedValueOnce(
    new ApiError(status, { code: 'TEST', message: '合成冲突' }),
  )
  const { w } = await setup()
  await choose(w)
  await submit(w)
  expect(w.text()).toContain('当前选择已保留')
  expect(button(w, '保存岗位水平').attributes('disabled')).toBeDefined()
  await submit(w)
  expect(api.save).toHaveBeenCalledTimes(1)
})
it('未知保存结果仅恢复同键同正文', async () => {
  vi.mocked(api.save).mockRejectedValueOnce(new Error('合成丢失响应'))
  const { w } = await setup()
  await choose(w)
  await submit(w)
  expect(w.text()).toContain('保存结果尚未确认')
  const first = vi.mocked(api.save).mock.calls[0]
  await button(w, '恢复原请求回执').trigger('click')
  await flushPromises()
  expect(vi.mocked(api.save).mock.calls[1]).toEqual(first)
})
it.each([401, 403, 404])('保存失去权限%s即清空私有内容', async (status) => {
  vi.mocked(api.save).mockRejectedValueOnce(
    new ApiError(status, { code: 'TEST', message: '合成拒绝' }),
  )
  const { w } = await setup()
  await choose(w)
  await submit(w)
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('合成位置岗位')
})
it('父项目停用仍可明确清空原要求', async () => {
  const c = structuredClone(context)
  c.parentSport.enabled = false
  c.draft.sportLevelRequirement = {
    mode: 'ANY',
    hardRequired: false,
    sport,
    selection: null,
  } as never
  vi.mocked(api.context).mockResolvedValue(c)
  const { w } = await setup()
  expect(w.get('#position-sport-level-mode').attributes('disabled')).toBeUndefined()
  await w.get('#position-sport-level-mode').setValue('UNKNOWN')
  await w.get('#position-sport-level-confirm').setValue(true)
  await submit(w)
  expect(api.save).toHaveBeenCalledWith(
    '11',
    'DEV',
    {
      expectedVersion: 1,
      mode: 'UNKNOWN',
      hardRequired: false,
      scaleId: null,
      minimumIndex: null,
      maximumIndex: null,
      targetIndex: null,
    },
    expect.any(String),
  )
})
it('读取版本不一致不得保存', async () => {
  const c = structuredClone(context)
  c.parentVersion = 2
  vi.mocked(api.context).mockResolvedValue(c)
  const { w } = await setup()
  expect(w.text()).toContain('读取版本不一致')
  expect(w.get('fieldset').attributes('disabled')).toBeDefined()
})
it('身份改变隐藏旧内容及丢弃迟到保存响应', async () => {
  let finish!: (v: { id: string; version: number; lifecycle: string }) => void
  vi.mocked(api.save).mockImplementationOnce(() => new Promise((r) => (finish = r)))
  const { w, session } = await setup()
  await choose(w)
  await w.get('form').trigger('submit')
  session.user = null
  await flushPromises()
  finish({ id: '11', version: 2, lifecycle: 'ACTIVE' })
  await flushPromises()
  expect(w.find('form').exists()).toBe(false)
  expect(w.text()).not.toContain('岗位体育水平已保存')
})
