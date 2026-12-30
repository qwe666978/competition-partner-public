import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { flushPromises, mount } from '@vue/test-utils'
import { useSessionStore } from '../../../stores/session'
import OfficialLinks from './OfficialLinks.vue'
import { clipboard } from './copy'
import { outboundApi } from './api'
import { outboundNavigation } from './navigation'
import type { PublicLink } from './types'
vi.mock('./api', () => ({ outboundApi: { read: vi.fn() } }))
vi.mock('./navigation', () => ({ outboundNavigation: { open: vi.fn() } }))
const summary: PublicLink = {
  id: '71',
  type: 'ANNOUNCEMENT',
  asciiHost: 'example.com',
  unicodeHost: 'example.com',
  url: 'https://example.com/notice?q=1#details',
}
beforeEach(() => {
  vi.restoreAllMocks()
  vi.clearAllMocks()
  vi.spyOn(clipboard, 'write').mockResolvedValue()
})
async function setup(links: PublicLink[] = [{ ...summary }]) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/competitions/:id', component: { template: '<p />' } }],
  })
  await router.push('/competitions/11')
  const wrapper = mount(OfficialLinks, {
    props: {
      scopeId: '11',
      revisionId: '111',
      revisionNo: 1,
      links,
      entryMode: 'INDIVIDUAL',
      sourceVerifiedAt: '2026-11-06T00:00:00Z',
    },
    global: { plugins: [pinia, router] },
  })
  await flushPromises()
  return { wrapper, router, session }
}
async function copy(wrapper: ReturnType<typeof mount>, label = '复制官方公告地址') {
  const button = wrapper.findAll('button').find((b) => b.text() === label)
  expect(button).toBeDefined()
  await button!.trigger('click')
  await flushPromises()
}
function deferred() {
  let resolve!: () => void
  const promise = new Promise<void>((done) => {
    resolve = done
  })
  return { promise, resolve }
}
describe('approved address display and manual copy', () => {
  it('separates announcement and registration and shows exact complete addresses', async () => {
    const registration: PublicLink = {
      ...summary,
      id: '72',
      type: 'REGISTRATION',
      url: 'https://example.com/signup',
    }
    const { wrapper } = await setup([summary, registration])
    expect(wrapper.findAll('textarea')[0]!.element.value).toBe(summary.url)
    expect(wrapper.findAll('textarea')[1]!.element.value).toBe(registration.url)
    expect(wrapper.text()).toContain('最近核验时间')
    wrapper.unmount()
  })
  it('copies exact URL including query and fragment, without calling DNS/navigation APIs', async () => {
    const { wrapper } = await setup()
    await copy(wrapper)
    expect(clipboard.write).toHaveBeenCalledExactlyOnceWith(summary.url)
    expect(wrapper.text()).toContain('地址已复制')
    expect(outboundApi.read).not.toHaveBeenCalled()
    expect(outboundNavigation.open).not.toHaveBeenCalled()
    wrapper.unmount()
  })
  it('has no external href, automatic navigation or dialog', async () => {
    const { wrapper } = await setup()
    expect(wrapper.find('a[href]').exists()).toBe(false)
    expect(wrapper.find('[role=dialog]').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('继续前往')
    expect(clipboard.write).not.toHaveBeenCalled()
    wrapper.unmount()
  })
  it('allows selecting a readonly complete address for manual copying', async () => {
    const { wrapper } = await setup()
    const text = wrapper.get('textarea')
    expect(text.attributes()).toHaveProperty('readonly')
    await text.trigger('focus')
    expect(text.element.selectionStart).toBe(0)
    expect(text.element.selectionEnd).toBe(summary.url.length)
    wrapper.unmount()
  })
  it('offers manual fallback when clipboard is denied and retries only on explicit action', async () => {
    vi.mocked(clipboard.write).mockRejectedValueOnce(new Error('denied'))
    const { wrapper } = await setup()
    await copy(wrapper)
    expect(wrapper.text()).toContain('手动复制')
    expect(wrapper.get('textarea').element.value).toBe(summary.url)
    expect(clipboard.write).toHaveBeenCalledTimes(1)
    await copy(wrapper)
    expect(wrapper.text()).toContain('地址已复制')
    expect(clipboard.write).toHaveBeenCalledTimes(2)
    wrapper.unmount()
  })
  it('copies the registration address independently', async () => {
    const link: PublicLink = { ...summary, type: 'REGISTRATION' }
    const { wrapper } = await setup([link])
    await copy(wrapper, '复制官方报名地址')
    expect(clipboard.write).toHaveBeenCalledWith(link.url)
    expect(wrapper.text()).toContain('复制不计为报名成功')
    wrapper.unmount()
  })
  it('handles an empty approved link list', async () => {
    const { wrapper } = await setup([])
    expect(wrapper.text()).toContain('没有可用的已审外链')
    expect(wrapper.find('textarea').exists()).toBe(false)
    expect(wrapper.find('button').exists()).toBe(false)
    wrapper.unmount()
  })
  it('shows an unknown verification time without inventing one', async () => {
    const { wrapper } = await setup()
    await wrapper.setProps({ sourceVerifiedAt: null })
    expect(wrapper.text()).toContain('未记录')
    wrapper.unmount()
  })
  it('does not require a site team for personal events', async () => {
    const { wrapper } = await setup()
    expect(wrapper.text()).toContain('无需在本站建队')
    await wrapper.setProps({ entryMode: 'TEAM' })
    expect(wrapper.text()).toContain('站内组队不等于官方报名')
    wrapper.unmount()
  })
  it('shows both IDN forms and warns about uppercase HTTP', async () => {
    const host = 'xn--fsqu00a.xn--55qx5d.cn'
    const { wrapper } = await setup([
      { ...summary, asciiHost: host, unicodeHost: '例子.公司.cn', url: `HTTP://${host}/notice` },
    ])
    expect(wrapper.text()).toContain(host)
    expect(wrapper.text()).toContain('例子.公司.cn')
    expect(wrapper.text()).toContain('未加密的HTTP')
    await copy(wrapper)
    expect(clipboard.write).toHaveBeenCalledWith(`HTTP://${host}/notice`)
    wrapper.unmount()
  })
  it.each([
    'javascript:alert(1)',
    '//example.com/a',
    'https://name:pass@example.com/a',
    'https://evil.example/a',
    'https://example.com:8080/a',
    'https://example.com/%0d%0aX:1',
    'https://example.com\\@evil.example/a',
    'https://127.0.0.1/a',
    'https://example.internal/a',
    'https://example.com/a b',
  ])('does not display or copy unsafe address %s', async (url) => {
    const { wrapper } = await setup([{ ...summary, url }])
    expect(wrapper.text()).toContain('地址不可显示')
    expect(wrapper.find('textarea').exists()).toBe(false)
    expect(wrapper.find('button').exists()).toBe(false)
    expect(clipboard.write).not.toHaveBeenCalled()
    wrapper.unmount()
  })
  it('clears copy feedback when the approved version changes', async () => {
    const { wrapper } = await setup()
    await copy(wrapper)
    await wrapper.setProps({
      revisionId: '112',
      revisionNo: 2,
      links: [{ ...summary, url: 'https://example.com/new' }],
    })
    expect(wrapper.text()).not.toContain('地址已复制')
    expect(wrapper.get('textarea').element.value).toBe('https://example.com/new')
    wrapper.unmount()
  })
  it('ignores a pending clipboard result after version replacement', async () => {
    const d = deferred()
    vi.mocked(clipboard.write).mockReturnValue(d.promise)
    const { wrapper } = await setup()
    await copy(wrapper)
    await wrapper.setProps({ revisionId: '112' })
    d.resolve()
    await flushPromises()
    expect(wrapper.text()).not.toContain('地址已复制')
    wrapper.unmount()
  })
  it('ignores a late result after route changes', async () => {
    const d = deferred()
    vi.mocked(clipboard.write).mockReturnValue(d.promise)
    const { wrapper, router } = await setup()
    await copy(wrapper)
    await router.push('/competitions/22')
    d.resolve()
    await flushPromises()
    expect(wrapper.text()).not.toContain('地址已复制')
    wrapper.unmount()
  })
  it('ignores a late result after identity generation changes', async () => {
    const d = deferred()
    vi.mocked(clipboard.write).mockReturnValue(d.promise)
    const { wrapper, session } = await setup()
    await copy(wrapper)
    session.authGeneration++
    await flushPromises()
    d.resolve()
    await flushPromises()
    expect(wrapper.text()).not.toContain('地址已复制')
    wrapper.unmount()
  })
  it('clears transient messages on pagehide', async () => {
    const { wrapper } = await setup()
    await copy(wrapper)
    window.dispatchEvent(new Event('pagehide'))
    await flushPromises()
    expect(wrapper.text()).not.toContain('地址已复制')
    wrapper.unmount()
  })
})
