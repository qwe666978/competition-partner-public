import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import { nextTick } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import NavigationGroup from './NavigationGroup.vue'

describe('NavigationGroup', () => {
  it('首屏异步加载结束时保留已经打开的顶栏，真正跳转后才关闭', async () => {
    const history = createMemoryHistory()
    history.replace('/account?from=home')
    const router = createRouter({
      history,
      routes: [
        { path: '/account', component: { template: '<div />' } },
        { path: '/competitions', component: { template: '<div />' } },
      ],
    })
    const wrapper = mount(NavigationGroup, {
      props: { title: '竞赛信息', top: true },
      global: { plugins: [router] },
    })
    const menu = wrapper.element as HTMLDetailsElement
    menu.open = true
    await router.isReady()
    expect(menu.open).toBe(true)
    await router.push('/competitions')
    expect(menu.open).toBe(false)
    wrapper.unmount()
  })

  it('keeps links in the document while grouping them under a native disclosure', () => {
    const wrapper = mount(NavigationGroup, {
      props: { title: '合作资料' },
      slots: { default: '<a href="/account/matching-consent">独立授权</a>' },
    })
    expect(wrapper.get('summary').text()).toBe('合作资料')
    expect(wrapper.get('a').attributes('href')).toBe('/account/matching-consent')
    expect((wrapper.element as HTMLDetailsElement).open).toBe(false)
    wrapper.unmount()
  })
  it('Escape closes the current menu and returns keyboard focus to its summary', async () => {
    const wrapper = mount(NavigationGroup, {
      attachTo: document.body,
      props: { title: '我的团队', initialOpen: true },
    })
    expect((wrapper.element as HTMLDetailsElement).open).toBe(true)
    await wrapper.trigger('keydown', { key: 'Escape' })
    expect((wrapper.element as HTMLDetailsElement).open).toBe(false)
    expect(document.activeElement).toBe(wrapper.get('summary').element)
    wrapper.unmount()
  })
  it('outside pointer closes the panel without changing its links or submitting forms', async () => {
    const wrapper = mount(NavigationGroup, {
      attachTo: document.body,
      props: { title: '审核管理', initialOpen: true, top: true },
      slots: { default: '<a href="/admin/evidence-review-tasks">材料审核</a>' },
    })
    document.body.dispatchEvent(new Event('pointerdown', { bubbles: true }))
    await nextTick()
    expect((wrapper.element as HTMLDetailsElement).open).toBe(false)
    expect(wrapper.get('a').attributes('href')).toBe('/admin/evidence-review-tasks')
    wrapper.unmount()
  })
  it('does not collapse inline sections on pointerdown before the target click', async () => {
    const wrapper = mount(NavigationGroup, {
      attachTo: document.body,
      props: { title: '合作资料', initialOpen: true },
    })
    document.body.dispatchEvent(new Event('pointerdown', { bubbles: true }))
    await nextTick()
    expect((wrapper.element as HTMLDetailsElement).open).toBe(true)
    wrapper.unmount()
  })
})
