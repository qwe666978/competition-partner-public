import { mount, flushPromises } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, expect, it, vi } from 'vitest'
import { nextTick } from 'vue'
import AssistantPanel from './AssistantPanel.vue'
import { assistantApi, type AssistantAnswer } from './api'
import { useSessionStore } from '../../stores/session'
import type { UserProfile } from '../auth/types'
import { ApiError } from '../../api/http'
import { esportsEnabled } from '../release/features'

vi.mock('./api', () => ({ assistantApi: { status: vi.fn(), ask: vi.fn() } }))
const profile = { id: '1', nickname: '本机用户', roles: ['USER'] } as UserProfile
const ready = {
  eligible: true,
  configured: true,
  reason: '',
  remainingMicros: 1000000,
  disclosureVersion: 'V1',
  disclosure: '将发送至DeepSeek',
}
function setup(loggedIn = true) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.user = loggedIn ? profile : null
  const wrapper = mount(AssistantPanel, {
    global: {
      plugins: [pinia],
      stubs: {
        ElDrawer: {
          name: 'ElDrawer',
          props: ['modelValue'],
          template:
            '<div v-if="modelValue"><slot name="header" titleId="assistant-title-test" /><slot /></div>',
        },
        RouterLink: { props: ['to'], template: '<a :href="to"><slot /></a>' },
      },
    },
  })
  return { wrapper, session }
}
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(assistantApi.status).mockResolvedValue(ready)
})
const preview = { title: '本机核对', explanation: '仅在本地', draft: '科技创新岗位，解释推荐' }
it('preserves an existing draft on cancel and requires fresh confirmation on import', async () => {
  const { wrapper } = setup()
  await wrapper.get('button').trigger('click')
  await flushPromises()
  await wrapper.get('textarea').setValue('原问题')
  await wrapper.get('input').setValue(true)
  await wrapper.vm.explain(preview)
  await flushPromises()
  expect(wrapper.get('.context-preview').text()).toContain(preview.draft)
  await wrapper.get('.cancel-preview').trigger('click')
  expect(wrapper.get('textarea').element.value).toBe('原问题')
  await wrapper.vm.explain(preview)
  await flushPromises()
  await wrapper.get('.apply-preview').trigger('click')
  expect(wrapper.get('textarea').element.value).toBe(preview.draft)
  expect(wrapper.get('input').element.checked).toBe(false)
  await wrapper.get('form').trigger('submit')
  expect(assistantApi.ask).not.toHaveBeenCalled()
  vi.mocked(assistantApi.ask).mockResolvedValue({
    operationKey: 'test',
    text: '已收到',
    sources: [],
  })
  await wrapper.get('input').setValue(true)
  await wrapper.get('form').trigger('submit')
  await flushPromises()
  expect(assistantApi.ask).toHaveBeenCalledTimes(1)
  expect(vi.mocked(assistantApi.ask).mock.calls[0]?.slice(0, 2)).toEqual([preview.draft, []])
})
it('drops an outstanding context when the account changes or the user is ineligible', async () => {
  const { wrapper, session } = setup()
  await wrapper.vm.explain(preview)
  await flushPromises()
  expect(wrapper.text()).toContain(preview.draft)
  session.user = { ...profile, id: '15' }
  await flushPromises()
  expect(wrapper.text()).not.toContain(preview.draft)
  vi.mocked(assistantApi.status).mockResolvedValue({ ...ready, eligible: false })
  await wrapper.vm.explain(preview)
  await flushPromises()
  expect(wrapper.text()).not.toContain(preview.draft)
  expect(wrapper.find('.apply-preview').exists()).toBe(false)
  expect(assistantApi.ask).not.toHaveBeenCalled()
})
it('uses neutral visible labels while retaining the provider in privacy details', async () => {
  const { wrapper } = setup()
  await wrapper.get('button').trigger('click')
  await flushPromises()
  expect(wrapper.get('.assistant-confirm').text()).toContain('第三方 AI 服务')
  expect(wrapper.get('.assistant-confirm').text()).not.toContain('DeepSeek')
  expect(wrapper.get('.assistant-powered').text()).toBe('AI 生成 · 临时会话')
  expect(wrapper.get('.assistant-info').text()).toContain('DeepSeek')
  expect(wrapper.get('.assistant-info').attributes('open')).toBeUndefined()
})
it('disables sends when the shared daily budget is empty and lets the user refresh', async () => {
  vi.mocked(assistantApi.status).mockResolvedValueOnce({ ...ready, remainingMicros: 0 })
  const { wrapper } = setup()
  await wrapper.get('button').trigger('click')
  await flushPromises()
  await wrapper.get('textarea').setValue('问题')
  await wrapper.get('input').setValue(true)
  await wrapper.get('form').trigger('submit')
  expect(assistantApi.ask).not.toHaveBeenCalled()
  expect(wrapper.text()).toContain('今日额度已用完')
  await wrapper.get('.assistant-recheck').trigger('click')
  await flushPromises()
  expect(wrapper.get('button[type=submit]').attributes('disabled')).toBeUndefined()
  expect(assistantApi.ask).not.toHaveBeenCalled()
})
it('allows a status-only retry on network failure and warns before pricing expires', async () => {
  vi.mocked(assistantApi.status)
    .mockRejectedValueOnce(new ApiError(0, { code: 'NETWORK_ERROR', message: '连接中断' }))
    .mockResolvedValueOnce({ ...ready, priceExpiringSoon: true, priceValidUntil: '2027-01-08' })
  const { wrapper } = setup()
  await wrapper.get('button').trigger('click')
  await flushPromises()
  expect(wrapper.text()).toContain('状态读取失败')
  expect(wrapper.text()).not.toContain('暂未启用')
  await wrapper.get('.assistant-error button').trigger('click')
  await flushPromises()
  expect(wrapper.get('.assistant-status').text()).toContain('2027-01-08')
  expect(assistantApi.ask).not.toHaveBeenCalled()
})
it.each(['ASSISTANT_BUDGET', 'ASSISTANT_BUSY', 'ASSISTANT_RATE_LIMIT'])(
  'does not suggest a paid replay for %s',
  async (code) => {
    vi.mocked(assistantApi.ask).mockRejectedValue(
      new ApiError(429, { code, message: '暂时无法发送' }),
    )
    const { wrapper } = setup()
    await wrapper.get('button').trigger('click')
    await flushPromises()
    await wrapper.get('textarea').setValue('如何发布招募')
    await wrapper.get('input').setValue(true)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(assistantApi.ask).toHaveBeenCalledTimes(1)
    expect(wrapper.text()).not.toContain('再次计费')
    expect(wrapper.get('textarea').element.value).toBe('如何发布招募')
    if (code === 'ASSISTANT_BUDGET') {
      expect(wrapper.get('button[type=submit]').attributes('disabled')).toBeDefined()
      await wrapper.get('textarea').setValue('招募')
      expect(wrapper.get('button[type=submit]').attributes('disabled')).toBeUndefined()
    }
  },
)
it('ignores previous identity status even when that request completes last', async () => {
  let finish!: (v: typeof ready) => void
  vi.mocked(assistantApi.status).mockReturnValueOnce(new Promise((resolve) => (finish = resolve)))
  const { wrapper, session } = setup()
  await wrapper.get('button').trigger('click')
  session.user = { ...profile, id: '2' }
  await flushPromises()
  finish({ ...ready, configured: false, reason: '旧账号' })
  await flushPromises()
  expect(wrapper.text()).not.toContain('旧账号')
  expect(wrapper.text()).toContain('网站操作助手')
})
it('prevents a rapid reopen until the previous drawer close transition ends', async () => {
  const { wrapper } = setup()
  const launch = wrapper.get('button')
  await launch.trigger('click')
  const drawer = wrapper.findComponent({ name: 'ElDrawer' })
  drawer.vm.$emit('close')
  await nextTick()
  expect(launch.attributes('disabled')).toBeDefined()
  drawer.vm.$emit('closed')
  drawer.vm.$emit('update:modelValue', false)
  await nextTick()
  await launch.trigger('click')
  expect(launch.attributes('aria-expanded')).toBe('true')
})
it('requires login without reading an assistant endpoint', async () => {
  const { wrapper } = setup(false)
  await wrapper.get('button').trigger('click')
  expect(wrapper.text()).toContain('成年账号登录')
  expect(wrapper.find('.assistant-clear').exists()).toBe(false)
  expect(assistantApi.status).not.toHaveBeenCalled()
})
it('unconfigured state cannot send or silently substitute a model', async () => {
  vi.mocked(assistantApi.status).mockResolvedValue({
    ...ready,
    configured: false,
    reason: '尚未配置密钥',
  })
  const { wrapper } = setup()
  await wrapper.get('button').trigger('click')
  await flushPromises()
  await wrapper.get('textarea').setValue('怎么发布招募？')
  await wrapper.get('input').setValue(true)
  expect(wrapper.get('button[type=submit]').attributes('disabled')).toBeDefined()
  expect(wrapper.text()).toContain('尚未配置密钥')
})
it('sends only after confirmation and renders untrusted output as text', async () => {
  vi.mocked(assistantApi.ask).mockResolvedValue({
    operationKey: 'key',
    text: '<script>bad()</script>',
    sources: [
      { title: '恶意', path: 'https://evil.test' },
      { title: '队伍', path: '/teams' },
    ],
  })
  const { wrapper } = setup()
  await wrapper.get('button').trigger('click')
  await flushPromises()
  await wrapper.get('textarea').setValue('怎么发布招募？')
  expect(wrapper.get('button[type=submit]').attributes('disabled')).toBeDefined()
  await wrapper.get('input').setValue(true)
  await wrapper.get('form').trigger('submit')
  await flushPromises()
  expect(assistantApi.ask).toHaveBeenCalledTimes(1)
  expect(wrapper.find('script').exists()).toBe(false)
  expect(wrapper.text()).toContain('<script>bad()</script>')
  expect(wrapper.find('a[href="https://evil.test"]').exists()).toBe(false)
})
it.each([false, true])('只接受导航中的完整固定地址，电竞开启状态为 %s', async (enabled) => {
  const previous = esportsEnabled.value
  esportsEnabled.value = enabled
  const publicPaths = [
    '/account/matching-setup',
    '/account/matching-setup?area=sports',
    '/account/recommendations?categoryCode=SPORTS',
    '/account/personal-location',
    '/account/personal-cooperation',
    '/account/security',
    '/account/competition-favorites',
  ]
  const gamePaths = [
    '/account/game-profile',
    '/account/matching-setup?area=esports',
    '/account/recommendations?categoryCode=ESPORTS',
  ]
  const rejected = [
    '/account/matching-setup?area=sports&next=/admin',
    '/account/recommendations?categoryCode=SPORTS&candidateId=1',
    '/account/matching-setup?area=unknown',
    '/account/matching-setup?area=esports&area=sports',
  ]
  vi.mocked(assistantApi.ask).mockResolvedValue({
    operationKey: 'links',
    text: '选择合作资料',
    sources: [...publicPaths, ...gamePaths, ...rejected].map((path) => ({ title: path, path })),
  })
  const { wrapper } = setup()
  try {
    await wrapper.get('button').trigger('click')
    await flushPromises()
    await wrapper.get('textarea').setValue('怎么填写体育资料？')
    await wrapper.get('input').setValue(true)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.findAll('.assistant-sources a').map((a) => a.attributes('href'))).toEqual(
      enabled ? [...publicPaths, ...gamePaths] : publicPaths,
    )
  } finally {
    wrapper.unmount()
    esportsEnabled.value = previous
  }
})
it('clears on identity change and discards a previous accounts late response', async () => {
  let finish!: (answer: AssistantAnswer) => void
  vi.mocked(assistantApi.ask).mockReturnValue(
    new Promise((resolve) => {
      finish = resolve
    }),
  )
  const { wrapper, session } = setup()
  await wrapper.get('button').trigger('click')
  await flushPromises()
  await wrapper.get('textarea').setValue('怎么发布招募？')
  await wrapper.get('input').setValue(true)
  await wrapper.get('form').trigger('submit')
  session.user = { ...profile, id: '2' }
  session.authGeneration++
  await nextTick()
  finish({ operationKey: 'old', text: '上一个账号的回答', sources: [] })
  await flushPromises()
  expect(wrapper.text()).not.toContain('上一个账号的回答')
  expect(wrapper.get('textarea').element.value).toBe('')
})
it('reuses the operation key after a lost response until the user explicitly asks anew', async () => {
  vi.mocked(assistantApi.ask).mockRejectedValue(
    new ApiError(502, { code: 'ASSISTANT_PROVIDER_UNAVAILABLE', message: '费用额度保留' }),
  )
  const { wrapper } = setup()
  await wrapper.get('button').trigger('click')
  await flushPromises()
  await wrapper.get('textarea').setValue('怎么发布招募？')
  await wrapper.get('input').setValue(true)
  await wrapper.get('form').trigger('submit')
  await flushPromises()
  const first = vi.mocked(assistantApi.ask).mock.calls[0]![2]
  await wrapper.get('form').trigger('submit')
  await flushPromises()
  expect(vi.mocked(assistantApi.ask).mock.calls[1]![2]).toBe(first)
  await wrapper
    .findAll('button')
    .find((b) => b.text().includes('作为新问题重问'))!
    .trigger('click')
  await flushPromises()
  expect(vi.mocked(assistantApi.ask).mock.calls[2]![2]).not.toBe(first)
})
it('keeps the panel closed when an in-flight answer arrives', async () => {
  let finish!: (answer: AssistantAnswer) => void
  vi.mocked(assistantApi.ask).mockReturnValue(
    new Promise((resolve) => {
      finish = resolve
    }),
  )
  const { wrapper } = setup()
  await wrapper.get('button').trigger('click')
  await flushPromises()
  await wrapper.get('textarea').setValue('怎么发布招募？')
  await wrapper.get('input').setValue(true)
  await wrapper.get('form').trigger('submit')
  wrapper.findComponent({ name: 'ElDrawer' }).vm.$emit('update:modelValue', false)
  await nextTick()
  finish({ operationKey: 'late', text: '完成后的回答', sources: [] })
  await flushPromises()
  expect(wrapper.find('textarea').exists()).toBe(false)
  await wrapper.get('button').trigger('click')
  await flushPromises()
  expect(wrapper.text()).toContain('完成后的回答')
})
it('supports Enter but does not send during Chinese composition or Shift+Enter', async () => {
  vi.mocked(assistantApi.ask).mockResolvedValue({
    operationKey: 'new',
    text: '操作说明',
    sources: [],
  })
  const { wrapper } = setup()
  await wrapper.get('button').trigger('click')
  await flushPromises()
  await wrapper.get('textarea').setValue('怎么发布招募？')
  await wrapper.get('input').setValue(true)
  await wrapper.get('textarea').trigger('compositionstart')
  await wrapper.get('textarea').trigger('keydown', { key: 'Enter' })
  expect(assistantApi.ask).not.toHaveBeenCalled()
  await wrapper.get('textarea').trigger('compositionend')
  await wrapper.get('textarea').trigger('keydown', { key: 'Enter', shiftKey: true })
  expect(assistantApi.ask).not.toHaveBeenCalled()
  await wrapper.get('textarea').trigger('keydown', { key: 'Enter' })
  await flushPromises()
  expect(assistantApi.ask).toHaveBeenCalledTimes(1)
})
it('shows the pending question immediately, with a waiting state and a cleared composer', async () => {
  let finish!: (answer: AssistantAnswer) => void
  vi.mocked(assistantApi.ask).mockReturnValue(
    new Promise((resolve) => {
      finish = resolve
    }),
  )
  const { wrapper } = setup()
  await wrapper.get('button').trigger('click')
  await flushPromises()
  await wrapper.get('textarea').setValue('怎么发布招募？')
  await wrapper.get('input').setValue(true)
  await wrapper.get('form').trigger('submit')
  expect(wrapper.get('.assistant-turn.user').text()).toContain('怎么发布招募？')
  expect(wrapper.text()).toContain('正在整理操作说明')
  expect(wrapper.get('textarea').element.value).toBe('')
  finish({ operationKey: 'new', text: '具体说明', sources: [] })
  await flushPromises()
  expect(wrapper.findAll('.assistant-turn.user')).toHaveLength(1)
})
