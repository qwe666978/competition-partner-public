import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { flushPromises, mount } from '@vue/test-utils'
import { ApiError } from '../../../api/http'
import { useSessionStore } from '../../../stores/session'
import MatchingProfilePage from './MatchingProfilePage.vue'
import { matchingProfileApi } from './api'
import type { MatchingProfile, ProfileOptions } from './types'
vi.mock('./api', () => ({ matchingProfileApi: { read: vi.fn(), options: vi.fn(), save: vi.fn() } }))
const options: ProfileOptions = {
  domains: [{ code: 'TEST', label: '测试领域' }],
  levels: [
    { value: 1, label: '测试入门' },
    { value: 3, label: '测试熟练' },
  ],
  cooperationModes: [{ code: 'ONLINE', label: '测试线上合作' }],
  goals: [{ code: 'LEARNING', label: '测试学习目标' }],
  cooperationPreferences: [{ code: 'ASYNC', label: '测试异步合作' }],
  skills: [{ id: '101', domain: 'TEST', code: 'TEST_SKILL', name: '服务器提供的测试技能' }],
}
const empty: MatchingProfile = {
  version: 0,
  timeZone: 'Asia/Shanghai',
  cooperationMode: null,
  goals: [],
  cooperationPreferences: [],
  skills: [],
  availability: [],
}
function deferred<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((done) => (resolve = done))
  return { promise, resolve }
}
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(matchingProfileApi.options).mockResolvedValue(options)
  vi.mocked(matchingProfileApi.read).mockResolvedValue(structuredClone(empty))
})
async function setup(loggedIn = true) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (loggedIn)
    session.user = {
      id: '1',
      email: 'ui@example.test',
      nickname: 'UI测试',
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
      { path: '/account/matching-profile', component: MatchingProfilePage },
      { path: '/account', component: { template: '<p>个人资料</p>' } },
      { path: '/', component: { template: '<p>首页</p>' } },
      { path: '/login', component: { template: '<p>登录</p>' } },
    ],
  })
  await router.push('/account/matching-profile')
  const wrapper = mount(MatchingProfilePage, { global: { plugins: [pinia, router] } })
  await flushPromises()
  return wrapper
}

describe('private matching profile editor', () => {
  it('requires login and does not request another user profile', async () => {
    const wrapper = await setup(false)
    expect(wrapper.text()).toContain('登录后填写合作资料')
    expect(matchingProfileApi.read).not.toHaveBeenCalled()
  })
  it('shows an empty profile and dynamically reads skills and preferences from the server', async () => {
    const wrapper = await setup()
    expect(wrapper.text()).toContain('尚未填写技能')
    expect(wrapper.text()).toContain('尚未填写时间')
    expect(wrapper.text()).toContain('测试学习目标')
    const add = wrapper.findAll('button').find((button) => button.text() === '添加技能')!
    await add.trigger('click')
    expect(wrapper.get('#skill-0').text()).toContain('服务器提供的测试技能')
  })
  it('reports a failed read and recovers through an explicit retry', async () => {
    vi.mocked(matchingProfileApi.read).mockRejectedValueOnce(
      new ApiError(503, { code: 'UNAVAILABLE', message: '测试服务暂不可用' }),
    )
    const wrapper = await setup()
    expect(wrapper.text()).toContain('测试服务暂不可用')
    await wrapper.get('button').trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('尚未填写技能')
  })
  it('preserves unsaved input after a real-shaped conflict and only replaces it on manual reload', async () => {
    vi.mocked(matchingProfileApi.save).mockRejectedValueOnce(
      new ApiError(409, { code: 'MATCH_PROFILE_VERSION_CONFLICT', message: '版本冲突' }),
    )
    const wrapper = await setup()
    await wrapper.get('#time-zone').setValue('Asia/Tokyo')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('本页输入已保留')
    expect((wrapper.get('#time-zone').element as HTMLInputElement).value).toBe('Asia/Tokyo')
    expect(matchingProfileApi.read).toHaveBeenCalledTimes(1)
    const saveButton = wrapper.findAll('button').find((button) => button.text() === '保存合作资料')!
    expect(saveButton.attributes('disabled')).toBeDefined()
    vi.mocked(matchingProfileApi.read).mockResolvedValueOnce({
      ...empty,
      version: 1,
      timeZone: 'UTC',
    })
    await wrapper
      .findAll('button')
      .find((button) => button.text().includes('读取服务器版本'))!
      .trigger('click')
    await flushPromises()
    expect((wrapper.get('#time-zone').element as HTMLInputElement).value).toBe('UTC')
    expect(wrapper.text()).not.toContain('本页输入已保留')
  })
  it('loads the new user while an old read is pending and discards the late old profile', async () => {
    const oldRead = deferred<MatchingProfile>()
    vi.mocked(matchingProfileApi.read)
      .mockReset()
      .mockReturnValueOnce(oldRead.promise)
      .mockResolvedValueOnce({ ...empty, version: 2, timeZone: 'UTC' })
    const wrapper = await setup()
    const session = useSessionStore()
    session.user = { ...session.user!, id: '2', email: 'other@example.test' }
    await flushPromises()
    expect(matchingProfileApi.read).toHaveBeenCalledTimes(2)
    expect((wrapper.get('#time-zone').element as HTMLInputElement).value).toBe('UTC')
    oldRead.resolve({ ...empty, timeZone: 'Asia/Tokyo' })
    await flushPromises()
    expect((wrapper.get('#time-zone').element as HTMLInputElement).value).toBe('UTC')
  })
  it('never fills a different user form from a late save response', async () => {
    const oldSave = deferred<MatchingProfile>()
    vi.mocked(matchingProfileApi.save).mockReturnValueOnce(oldSave.promise)
    const wrapper = await setup()
    await wrapper.get('#time-zone').setValue('Asia/Tokyo')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(matchingProfileApi.save).toHaveBeenCalledTimes(1)
    vi.mocked(matchingProfileApi.read).mockResolvedValueOnce({
      ...empty,
      version: 5,
      timeZone: 'UTC',
    })
    const session = useSessionStore()
    session.user = { ...session.user!, id: '2', email: 'other@example.test' }
    await flushPromises()
    oldSave.resolve({ ...empty, version: 1, timeZone: 'Asia/Tokyo' })
    await flushPromises()
    expect((wrapper.get('#time-zone').element as HTMLInputElement).value).toBe('UTC')
    expect(wrapper.text()).not.toContain('已保存，仅自己可见')
    const saveButton = wrapper.findAll('button').find((button) => button.text() === '保存合作资料')!
    expect(saveButton.attributes('disabled')).toBeUndefined()
  })
})
