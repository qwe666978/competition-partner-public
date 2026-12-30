import { test, expect } from '@playwright/test'
import { readFile } from 'node:fs/promises'
import { account, freshMinute } from './helpers/experience-source'
import {
  evidenceFixture as fixture,
  syntheticPng as png,
  reviewConsent as consent,
} from './helpers/evidence-review'
import { localReviewer, closeLocalReviewer } from './helpers/local-reviewer'
test.use({ trace: 'off' })
async function capture(page: import('@playwright/test').Page, name: string) {
  for (const width of [1280, 1440]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({ path: `output/playwright/review-${name}-${width}.png`, fullPage: true })
  }
}
test('real owner consent reviewer claim download and withdrawal close access', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(240000)
  await freshMinute()
  const f = await fixture(context),
    root = `/account/experiences/${f.id}/revisions/1/evidence-reviews`
  const reviewer = await localReviewer(browser)
  try {
    await page.goto(root)
    await page.getByRole('checkbox', { name: /材料 1/ }).check()
    await page.getByRole('checkbox', { name: consent, exact: true }).check()
    await capture(page, 'owner')
    await page.getByRole('button', { name: '提交材料审核申请', exact: true }).click()
    await expect(page.getByText(/已收到提交回执/)).toBeVisible()
    await page.getByRole('link', { name: '查看本次申请当前状态', exact: true }).click()
    await expect(page).toHaveURL(/\/evidence-reviews\/[0-9a-f-]{36}$/)
    const r = page.url().split('/').at(-1)!
    await expect(page.getByRole('heading', { name: '待审申请', exact: true })).toBeVisible()
    await capture(page, 'record')
    await reviewer.page.goto('http://127.0.0.1:5173/admin/evidence-review-tasks')
    await expect(
      reviewer.page.getByRole('heading', { name: '材料审核任务', exact: true }),
    ).toBeVisible()
    expect(await reviewer.page.content()).not.toContain('合成审核经历（非真实）')
    await capture(reviewer.page, 'queue')
    await reviewer.page
      .locator(`[data-request-id="${r}"]`)
      .getByRole('radio', { name: '选择领取此任务', exact: true })
      .check()
    await reviewer.page.getByRole('checkbox', { name: /我确认仅为本次任务/ }).check()
    await reviewer.page.getByRole('button', { name: '领取审核任务', exact: true }).click()
    await reviewer.page.getByRole('link', { name: '打开本次领取任务', exact: true }).click()
    await expect(
      reviewer.page.getByRole('heading', { name: '合成审核经历（非真实）', exact: true }),
    ).toBeVisible()
    await capture(reviewer.page, 'task')
    const downloaded = reviewer.page.waitForEvent('download')
    await reviewer.page.getByRole('button', { name: '下载授权材料 1', exact: true }).click()
    const d = await downloaded
    expect(await readFile((await d.path())!)).toEqual(png)
    // Claim advanced request state from 1 to 2. Owner must explicitly reread before withdrawing.
    await page.getByRole('button', { name: '重新读取当前状态', exact: true }).click()
    await expect(page.getByText(/申请状态版本 2/)).toBeVisible()
    await page.getByRole('checkbox', { name: /我确认撤回本次待审申请/ }).check()
    await page.getByRole('button', { name: '撤回审核授权', exact: true }).click()
    await expect(page.getByText(/已收到撤回回执/)).toBeVisible()
    await page.getByRole('button', { name: '重新读取当前状态', exact: true }).click()
    await expect(page.getByRole('heading', { name: '已撤回申请', exact: true })).toBeVisible()
    await reviewer.page.getByRole('button', { name: '下载授权材料 1', exact: true }).click()
    await expect(reviewer.page.getByText('未找到可访问的资料', { exact: true })).toBeVisible()
    await expect(
      reviewer.page.getByRole('heading', { name: '合成审核经历（非真实）', exact: true }),
    ).toHaveCount(0)
    const other = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
    try {
      await account(other)
      const p = await other.newPage()
      await p.goto(root + '/' + r)
      await expect(p.getByText('未找到可访问的资料', { exact: true })).toBeVisible()
      await p.goto('/admin/evidence-review-tasks')
      await expect(p.getByText('没有此页面的操作权限', { exact: true })).toBeVisible()
    } finally {
      await other.close()
    }
  } finally {
    await closeLocalReviewer(reviewer.context)
  }
})
test('real submit and withdrawal lost receipts retry original keys without a second request', async ({
  page,
  context,
}) => {
  test.setTimeout(240000)
  await freshMinute()
  const f = await fixture(context),
    root = `/account/experiences/${f.id}/revisions/1/evidence-reviews`,
    api = `/api/v1/me/experiences/${f.id}/revisions/1/evidence-reviews`
  await freshMinute()
  await page.goto(root)
  const submits: { key: string | undefined; body: unknown; result: unknown }[] = []
  await page.route('**' + api, async (route) => {
    if (route.request().method() !== 'POST') return route.continue()
    const response = await route.fetch()
    expect(response.status()).toBe(200)
    submits.push({
      key: route.request().headers()['idempotency-key'],
      body: route.request().postDataJSON(),
      result: (await response.json()).data,
    })
    if (submits.length === 1) return route.abort('failed')
    return route.fulfill({ response })
  })
  await page.getByRole('checkbox', { name: /材料 1/ }).check()
  await page.getByRole('checkbox', { name: consent, exact: true }).check()
  await page.getByRole('button', { name: '提交材料审核申请', exact: true }).click()
  await expect(page.getByText(/结果尚未确认/)).toBeVisible()
  await page.getByRole('button', { name: '重试原请求', exact: true }).click()
  await page.getByRole('link', { name: '查看本次申请当前状态', exact: true }).click()
  await expect(page).toHaveURL(/\/evidence-reviews\/[0-9a-f-]{36}$/)
  expect(submits).toHaveLength(2)
  expect(submits[1]).toEqual(submits[0])
  expect(submits[0]!.key).toBeTruthy()
  const r = page.url().split('/').at(-1)!,
    withdrawals: typeof submits = []
  await page.route('**' + api + '/' + r + '/withdraw', async (route) => {
    const response = await route.fetch()
    expect(response.status()).toBe(200)
    withdrawals.push({
      key: route.request().headers()['idempotency-key'],
      body: route.request().postDataJSON(),
      result: (await response.json()).data,
    })
    if (withdrawals.length === 1) return route.abort('failed')
    return route.fulfill({ response })
  })
  await page.getByRole('checkbox', { name: /我确认撤回本次待审申请/ }).check()
  await page.getByRole('button', { name: '撤回审核授权', exact: true }).click()
  await expect(page.getByText(/结果尚未确认/)).toBeVisible()
  await page.getByRole('button', { name: '重试原请求', exact: true }).click()
  await expect(page.getByText(/已收到撤回回执/)).toBeVisible()
  expect(withdrawals).toHaveLength(2)
  expect(withdrawals[1]).toEqual(withdrawals[0])
  expect(withdrawals[0]!.body).toEqual({ expectedRequestVersion: 1 })
  const current = (await (await context.request.get(api + '/' + r)).json()).data
  expect(current.request.status).toBe('WITHDRAWN')
  expect((await (await context.request.get(api)).json()).data.total).toBe(1)
  await freshMinute()
})
