import { describe, expect, it, vi } from 'vitest'
import { createPinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { flushPromises, mount } from '@vue/test-utils'
import AuthPage from './AuthPage.vue'
import { authApi } from './api'
import { ApiError } from '../../api/http'

vi.mock('./api', () => ({ authApi: { register: vi.fn(), login: vi.fn() } }))

describe('registration form', () => {
  it('does not submit without adult confirmation and preserves input on server failure', async () => {
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/register', name: 'register', component: AuthPage },
        { path: '/login', name: 'login', component: AuthPage },
      ],
    })
    await router.push('/register')
    const wrapper = mount(AuthPage, { global: { plugins: [createPinia(), router] } })
    await flushPromises()
    await wrapper.get('#nickname').setValue('测试者')
    await wrapper.get('#email').setValue('person@example.com')
    await wrapper.get('#password').setValue('test-password-123')
    await wrapper.get('form').trigger('submit')
    expect(wrapper.text()).toContain('本地测试仅向已满 18 岁')
    expect(authApi.register).not.toHaveBeenCalled()
    await wrapper.get('input[type="checkbox"]').setValue(true)
    vi.mocked(authApi.register).mockRejectedValue(
      new ApiError(503, { code: 'REGISTRATION_CLOSED', message: '注册暂未开放' }),
    )
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('注册暂未开放')
    expect((wrapper.get('#email').element as HTMLInputElement).value).toBe('person@example.com')
  })
})
