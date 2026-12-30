import { test, expect, type Page } from '@playwright/test'
import {
  base,
  reason,
  staff,
  submitted,
  cleanup,
  nextMinute,
  credentials,
  capture as capturePage,
} from './helpers/review-appeal'
const confirmation = '我已核对申诉对象、审核范围和选择，确认保存本次审核授权'
const capture = (page: Page, state: string) => capturePage(page, state, 'review-appeal-access')
async function saveAuthorization(page: Page, enabled: boolean) {
  await page
    .getByRole('checkbox', { name: '允许指定独立审核员处理本份申诉', exact: true })
    .setChecked(enabled)
  await page.getByRole('checkbox', { name: confirmation, exact: true }).check()
  await page.getByRole('button', { name: '保存审核授权', exact: true }).click()
  await expect(page.getByText(/审核授权操作回执已确认/)).toBeVisible()
  await page.getByRole('button', { name: '重新读取当前设置', exact: true }).click()
  await expect(
    page.getByRole('heading', {
      name: enabled ? '本次读取：已授权' : '本次读取：未授权',
      exact: true,
    }),
  ).toBeVisible()
}
test('real authorization, lost claim receipt, assigned read, revoke and original assignment recovery', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(240000)
  const a = await browser.newContext({ baseURL: base }),
    reviewer = await browser.newContext({ baseURL: base }),
    other = await browser.newContext({ baseURL: base })
  let fixture: Awaited<ReturnType<typeof submitted>> | undefined
  try {
    await nextMinute()
    fixture = await submitted(a, context)
    const f = fixture
    await staff(reviewer, 'MODERATOR')
    await staff(other, 'ADMIN')
    const queue = await reviewer.newPage(),
      detailPath = `/admin/review-appeal-tasks/${f.id}`
    await page.goto(f.own)
    await expect(page.getByRole('heading', { name: '本次读取：未授权', exact: true })).toBeVisible()
    await capture(page, 'off')
    await queue.goto('/admin/review-appeal-tasks')
    await expect(queue.getByText(/暂无可访问任务/)).toBeVisible()
    await capture(queue, 'empty')
    await nextMinute() // Keep the real default shared write limit unchanged.
    await saveAuthorization(page, true)
    await capture(page, 'on')
    await queue.getByRole('button', { name: '重新读取任务', exact: true }).click()
    await expect(queue.getByRole('heading', { name: '任务 ' + f.id, exact: true })).toBeVisible()
    await capture(queue, 'queue')
    expect(await queue.locator('body').innerText()).not.toContain(reason)
    const attempts: { key: string | undefined; body: string | null }[] = []
    await queue.route('**/api/v1/admin/review-appeal-tasks/' + f.id + '/claim', async (route) => {
      attempts.push({
        key: route.request().headers()['idempotency-key'],
        body: route.request().postData(),
      })
      const response = await route.fetch()
      expect(response.status()).toBe(200)
      if (attempts.length === 1) await route.abort('connectionfailed')
      else await route.fulfill({ response })
    })
    await queue.getByRole('radio', { name: '选择领取此任务', exact: true }).check()
    await queue
      .getByRole('checkbox', {
        name: '我确认仅为本次申诉审阅必要内容，不转发或另作他用',
        exact: true,
      })
      .check()
    await queue.getByRole('button', { name: '领取申诉审核任务', exact: true }).click()
    await expect(queue.getByText(/结果尚未确认/)).toBeVisible()
    await capture(queue, 'unknown')
    await queue.getByRole('button', { name: '重试原请求', exact: true }).click()
    await expect(queue.getByText(/领取回执已确认/)).toBeVisible()
    expect(attempts).toHaveLength(2)
    expect(attempts[1]).toEqual(attempts[0])
    await capture(queue, 'receipt')
    await queue.getByRole('link', { name: '打开本次领取任务', exact: true }).click()
    await expect(queue.locator('.appeal-reason')).toHaveText(reason)
    await capture(queue, 'detail')
    expect((await other.request.get(base + '/api/v1' + detailPath)).status()).toBe(404)
    expect((await a.request.get(base + '/api/v1' + detailPath)).status()).toBe(403)
    await saveAuthorization(page, false)
    await queue.getByRole('button', { name: '重新核对访问权限', exact: true }).click()
    await expect(
      queue.getByRole('heading', { name: '未找到可访问的资料', exact: true }),
    ).toBeVisible()
    await expect(queue.locator('.appeal-reason')).toHaveCount(0)
    await capture(queue, 'revoked')
    await saveAuthorization(page, true)
    await queue.getByRole('button', { name: '重新加载', exact: true }).click()
    await expect(queue.locator('.appeal-reason')).toHaveText(reason)
    const guest = await browser.newPage({ baseURL: base })
    try {
      await guest.goto(detailPath)
      await expect(guest.getByRole('heading', { name: '登录后继续', exact: true })).toBeVisible()
      await capture(guest, 'guest')
    } finally {
      await guest.close()
    }
  } finally {
    await a.close()
    await reviewer.close()
    await other.close()
    if (fixture) cleanup(fixture.a, fixture.b, fixture.team)
    credentials.clear()
  }
})
test('real lost authorization response freezes choice and replays exact request', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(180000)
  const a = await browser.newContext({ baseURL: base })
  let f: Awaited<ReturnType<typeof submitted>> | undefined
  try {
    await nextMinute()
    f = await submitted(a, context)
    await nextMinute()
    await page.goto(f.own)
    const attempts: { key: string | undefined; body: string | null }[] = []
    await page.route('**/api/v1' + f.root + '/review-authorization', async (route) => {
      if (route.request().method() !== 'POST') return route.continue()
      attempts.push({
        key: route.request().headers()['idempotency-key'],
        body: route.request().postData(),
      })
      const response = await route.fetch()
      expect(response.status()).toBe(200)
      if (attempts.length === 1) await route.abort('connectionfailed')
      else await route.fulfill({ response })
    })
    await page
      .getByRole('checkbox', { name: '允许指定独立审核员处理本份申诉', exact: true })
      .check()
    await page.getByRole('checkbox', { name: confirmation, exact: true }).check()
    await page.getByRole('button', { name: '保存审核授权', exact: true }).click()
    await expect(page.getByText(/结果尚未确认/)).toBeVisible()
    await expect(
      page.getByRole('checkbox', { name: '允许指定独立审核员处理本份申诉', exact: true }),
    ).toBeDisabled()
    await page.getByRole('button', { name: '重试原请求', exact: true }).click()
    await expect(page.getByText(/审核授权操作回执已确认/)).toBeVisible()
    expect(attempts[1]).toEqual(attempts[0])
    await page.getByRole('button', { name: '重新读取当前设置', exact: true }).click()
    await expect(page.getByRole('heading', { name: '本次读取：已授权', exact: true })).toBeVisible()
  } finally {
    await a.close()
    if (f) cleanup(f.a, f.b, f.team)
    credentials.clear()
  }
})
