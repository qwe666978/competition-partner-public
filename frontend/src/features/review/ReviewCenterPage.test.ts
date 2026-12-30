import { afterEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { flushPromises, mount } from '@vue/test-utils'
import { useSessionStore } from '../../stores/session'
import { http } from '../../api/http'
import type { UserProfile } from '../auth/types'
import Page from './ReviewCenterPage.vue'

const rows = [
  { teamId: '8', userId: '42' },
  { teamId: '7', userId: '43' },
]
const directory = (items = rows) => ({
  data: { data: { page: 1, size: 10, total: items.length, items } },
})
const pending = {
  data: {
    data: {
      state: 'PREPARATION_REQUIRED',
      submissionAvailable: false,
      policyVersion: 'P10_V1',
      terminationAt: null,
      opensAt: null,
      closesAt: null,
    },
  },
}
const dates = {
  policyVersion: 'P10_V1',
  terminationAt: '2026-03-01T00:00:00Z',
  opensAt: '2026-03-03T00:00:00Z',
  closesAt: '2026-03-31T00:00:00Z',
}
const eligible = { data: { data: { ...dates, state: 'ELIGIBLE', submissionAvailable: true } } }

async function show(signedIn = true) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.initialized = true
  if (signedIn) session.user = { id: '1', roles: ['USER'] } as UserProfile
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/:rest(.*)', component: Page }],
  })
  await router.push('/account/reviews')
  const page = mount(Page, { global: { plugins: [router, pinia] } })
  await flushPromises()
  return { page, session }
}
afterEach(() => vi.restoreAllMocks())
it('does not read partner data for guests', async () => {
  const get = vi.spyOn(http, 'get')
  await show(false)
  expect(get).not.toHaveBeenCalled()
})
it('loads eligibility only, ignores a stale response and clears on logout', async () => {
  let resolve!: (v: typeof eligible) => void
  const get = vi
    .spyOn(http, 'get')
    .mockResolvedValueOnce(directory())
    .mockImplementationOnce(() => new Promise((r) => (resolve = r)))
    .mockResolvedValueOnce({
      data: { data: { ...dates, state: 'ALREADY_REVIEWED', submissionAvailable: false } },
    })
  const { page, session } = await show()
  await page.findAll('.partners button')[1]!.trigger('click')
  await flushPromises()
  resolve(eligible)
  await flushPromises()
  expect(page.text()).toContain('已提交评价')
  expect(page.text()).not.toContain('填写私有评价')
  expect(get.mock.calls.map((x) => x[0])).toEqual([
    '/me/cooperation-partners',
    '/me/teams/8/reviews/42/eligibility',
    '/me/teams/7/reviews/43/eligibility',
  ])
  expect(page.get('a[href="/account/teams/7/received-reviews/43/appeal"]').text()).toContain('申诉')
  session.user = null
  await flushPromises()
  expect(page.text()).not.toContain('合作对象 #43')
})
it('does not prepare without explicit confirmation and rechecks after success', async () => {
  const get = vi
    .spyOn(http, 'get')
    .mockResolvedValueOnce(directory())
    .mockResolvedValueOnce(pending)
    .mockResolvedValueOnce({
      data: { data: { state: 'READY_TO_PREPARE', policyVersion: 'P10_V1' } },
    })
    .mockResolvedValueOnce(eligible)
  const post = vi
    .spyOn(http, 'post')
    .mockResolvedValueOnce({ data: { data: { ...dates, prepared: true } } })
  const { page } = await show()
  const button = page.get('section .el-button--primary')
  expect(button.attributes('disabled')).toBeDefined()
  expect(post).not.toHaveBeenCalled()
  await page.get('input[type="checkbox"]').setValue(true)
  await button.trigger('click')
  await flushPromises()
  expect(post).toHaveBeenCalledTimes(1)
  expect(post.mock.calls[0]![0]).toBe('/me/teams/8/cooperation-windows/42')
  expect(get.mock.calls.at(-1)?.[0]).toBe('/me/teams/8/reviews/42/eligibility')
  expect(page.get('a[href="/account/teams/8/reviews/42"]').text()).toBe('填写私有评价')
})
it('never renders an ambiguous partner directory or checks an invalid target', async () => {
  const get = vi.spyOn(http, 'get').mockResolvedValueOnce(directory([rows[0]!, rows[0]!]))
  const { page } = await show()
  expect(get).toHaveBeenCalledTimes(1)
  expect(page.find('.review-actions').exists()).toBe(false)
})
