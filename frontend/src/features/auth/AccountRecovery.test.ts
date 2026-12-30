import { mount, flushPromises, RouterLinkStub } from '@vue/test-utils'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { useSessionStore } from '../../stores/session'
import { http } from '../../api/http'
import ForgotPasswordPage from './ForgotPasswordPage.vue'
import RecoverySettingsPage from '../user/security/RecoverySettingsPage.vue'
import AdminAccountsPage from '../user/security/AdminAccountsPage.vue'

const replace = vi.hoisted(() => vi.fn())
vi.mock('vue-router', async (importOriginal) => ({
  ...(await importOriginal<typeof import('vue-router')>()),
  useRouter: () => ({ replace }),
}))
const global = { stubs: { RouterLink: RouterLinkStub } }
beforeEach(() => {
  setActivePinia(createPinia())
  replace.mockReset()
})
afterEach(() => vi.restoreAllMocks())
test('找回入口仅显示可用方法，重设后回登录页且地址中没有凭据', async () => {
  vi.spyOn(http, 'get').mockResolvedValue({ data: { data: { emailAvailable: false } } })
  const write = vi.spyOn(http, 'post').mockResolvedValue({})
  const w = mount(ForgotPasswordPage, { global })
  await flushPromises()
  expect(w.get('[value="RESET"]').attributes('disabled')).toBeDefined()
  expect(w.text()).toContain('本机未配置邮件服务')
  await w.get('[type=email]').setValue('demo@example.invalid')
  await w.get('[autocomplete=one-time-code]').setValue('SYNTHETIC-CODE')
  const passwords = w.findAll('[autocomplete=new-password]')
  await passwords[0]!.setValue('example-secret-only')
  await w.get('form').trigger('submit')
  expect(write).not.toHaveBeenCalled()
  await passwords[1]!.setValue('example-secret-only')
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(write).toHaveBeenCalledWith(
    '/auth/recovery/reset',
    expect.objectContaining({ method: 'OFFLINE' }),
  )
  expect(replace).toHaveBeenCalledWith({ name: 'login', query: { passwordChanged: '1' } })
  w.unmount()
})
test('生成时显式确认，身份变化立即隐藏恢复码', async () => {
  const session = useSessionStore()
  session.$patch({ user: { id: '8', roles: ['USER'] } })
  vi.spyOn(http, 'get').mockImplementation(async (p) => ({
    data: { data: p.endsWith('recovery') ? { emailAvailable: false } : [] },
  }))
  const write = vi
    .spyOn(http, 'post')
    .mockResolvedValue({ data: { data: { code: 'SYNTHETIC-ONE-TIME' } } })
  const w = mount(RecoverySettingsPage, { global })
  await flushPromises()
  await w.get('[autocomplete=current-password]').setValue('example-secret-only')
  await w.get('form').trigger('submit')
  expect(write).not.toHaveBeenCalled()
  await w.get('input[type=checkbox]').setValue(true)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(w.text()).toContain('SYNTHETIC-ONE-TIME')
  session.$patch({ user: null })
  await flushPromises()
  expect(w.text()).not.toContain('SYNTHETIC-ONE-TIME')
  w.unmount()
})
test('管理员需复核，先前已恢复的停用申请不再出现操作入口', async () => {
  useSessionStore().$patch({ user: { id: '1', roles: ['ADMIN'] } })
  const base = { requestId: '22', userId: '8', actorId: '1', createdAt: '2026-01-01T00:00:00Z' }
  vi.spyOn(http, 'get').mockImplementation(async (p) => ({
    data: {
      data: p.endsWith('actions')
        ? [
            { ...base, newStatus: 'ACTIVE' },
            { ...base, newStatus: 'DISABLED' },
          ]
        : [{ ...base, changeType: 'CLOSE' }],
    },
  }))
  const write = vi.spyOn(http, 'post').mockResolvedValue({})
  const w = mount(AdminAccountsPage, { global })
  await flushPromises()
  expect(w.findAll('button').some((b) => b.text() === '恢复登录')).toBe(false)
  await w
    .findAll('button')
    .find((b) => b.text() === '处理申请')!
    .trigger('click')
  await w.get('form').trigger('submit')
  expect(write).not.toHaveBeenCalled()
  await w.get('textarea').setValue('测试说明')
  await w.get('input[type=checkbox]').setValue(true)
  await w.get('form').trigger('submit')
  expect(write).toHaveBeenCalledWith('/admin/account-requests/22/decision', {
    confirmed: true,
    accept: false,
    explanation: '测试说明',
  })
  w.unmount()
})
test('停用前提示本人记录编号，切换身份后不残留', async () => {
  const session = useSessionStore()
  session.$patch({ user: { id: '138', roles: ['USER'] } })
  vi.spyOn(http, 'get').mockImplementation(async (p) => ({
    data: { data: p.endsWith('recovery') ? { emailAvailable: false } : [] },
  }))
  const w = mount(RecoverySettingsPage, { global })
  await flushPromises()
  expect(w.text()).not.toContain('#138')
  await w
    .findAll('button')
    .find((b) => b.text() === '申请停用')!
    .trigger('click')
  expect(w.text()).toContain('#138')
  expect(w.text()).toContain('请勿提供密码或恢复码')
  session.$patch({ user: null })
  await flushPromises()
  expect(w.text()).not.toContain('#138')
  w.unmount()
})
test('编号按字符串同时查询申请和变更，修改中禁用旧对象操作，清除后恢复默认范围', async () => {
  useSessionStore().$patch({ user: { id: '1', roles: ['ADMIN'] } })
  const id = '9007199254740993'
  const read = vi.spyOn(http, 'get').mockImplementation(async (url, cfg) => ({
    data: {
      data:
        url.endsWith('actions') && (cfg?.params as { userId?: string } | undefined)?.userId === id
          ? [
              {
                userId: id,
                requestId: 'a',
                newStatus: 'DISABLED',
                createdAt: '2026-01-01T00:00:00Z',
              },
            ]
          : [],
    },
  }))
  const w = mount(AdminAccountsPage, { global })
  await flushPromises()
  const input = w.get('input[inputmode=numeric]')
  const form = w.get('form[role=search]')
  for (const invalid of ['-3', '8.5', '0001', '9223372036854775808']) {
    await input.setValue(invalid)
    await form.trigger('submit')
    expect(w.get('[role=alert]').text()).toContain('数字编号')
  }
  expect(read).toHaveBeenCalledTimes(2)
  await input.setValue(id)
  await form.trigger('submit')
  await flushPromises()
  for (const endpoint of ['account-requests', 'account-actions']) {
    expect(read).toHaveBeenCalledWith('/admin/' + endpoint, { params: { userId: id } })
  }
  const restore = () => w.findAll('button').find((b) => b.text() === '恢复登录')
  expect(restore()!.attributes('disabled')).toBeUndefined()
  await input.setValue('3')
  expect(restore()!.attributes('disabled')).toBeDefined()
  await w
    .findAll('button')
    .find((b) => b.text() === '清除筛选')!
    .trigger('click')
  await flushPromises()
  expect(restore()).toBeUndefined()
  expect(w.text()).not.toContain(id)
  expect(read).toHaveBeenCalledTimes(6)
  w.unmount()
})
test('返回其他账号时不显示处理按钮，退出后清除查询编号', async () => {
  const session = useSessionStore()
  session.$patch({ user: { id: '1', roles: ['ADMIN'] } })
  const read = vi.spyOn(http, 'get').mockResolvedValue({ data: { data: [] } })
  const write = vi.spyOn(http, 'post')
  const w = mount(AdminAccountsPage, { global })
  await flushPromises()
  read.mockResolvedValueOnce({
    data: { data: [{ requestId: 'a', userId: '289', changeType: 'DEACTIVATE' }] },
  })
  await w.get('input[inputmode=numeric]').setValue('298')
  await w.get('form[role=search]').trigger('submit')
  await flushPromises()
  expect(w.text()).toContain('暂时无法读取资料')
  expect(w.text()).not.toContain('289')
  expect(w.text()).not.toContain('处理申请')
  expect(write).not.toHaveBeenCalled()
  session.$patch({ user: null })
  await flushPromises()
  session.$patch({ user: { id: '2', roles: ['ADMIN'] } })
  await flushPromises()
  expect((w.get('input[inputmode=numeric]').element as HTMLInputElement).value).toBe('')
  expect(w.text()).not.toContain('298')
  expect(w.text()).toContain('查看所有账号')
  w.unmount()
})
