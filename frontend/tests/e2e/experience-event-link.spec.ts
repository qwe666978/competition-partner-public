import { randomUUID } from 'node:crypto'
import { expect, test } from '@playwright/test'
import { account, fixture, freshMinute, write } from './helpers/experience-source'
test.use({ trace: 'off' })
test('real independent reference search unlink history and cross-kind guards stay private', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(180000)
  await freshMinute()
  const title = '合成独立赛事（非真实）-' + randomUUID()
  const f = await fixture(context, browser, { withTeam: false, sourceTitle: title })
  await page.goto('/account/experiences/' + f.id)
  await page
    .getByRole('navigation', { name: '经历管理' })
    .getByRole('link', { name: '赛事引用', exact: true })
    .click()
  await expect(page.getByRole('heading', { name: '引用站内赛事', exact: true })).toBeVisible()
  await page.getByLabel('按赛事标题搜索（最多100字）').fill(title)
  await page.getByRole('button', { name: '搜索赛事来源', exact: true }).click()
  await expect(page.locator('input[name=event-source]')).toHaveCount(1)
  await page.locator('input[name=event-source]').check()
  for (const width of [1440, 1280]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({
      path: `output/playwright/experience-event-link-${width}.png`,
      fullPage: true,
    })
  }
  await page.getByRole('checkbox', { name: '确认本次赛事引用变更并保留旧版本' }).check()
  const request = page.waitForRequest(
    (r) => r.method() === 'POST' && r.url().endsWith('/event-link'),
  )
  await page.getByRole('button', { name: '保存赛事引用变更', exact: true }).click()
  expect((await request).postDataJSON()).toEqual({
    expectedVersion: 1,
    action: 'LINK',
    scopeId: String(f.scopeId),
    expectedCompetitionRevisionId: String(f.revisionId),
  })
  await expect(
    page.getByText('赛事引用已保存，生成第 2 版。旧版本保留。', { exact: true }),
  ).toBeVisible()
  await expect(page.getByText('用户自述赛事引用 · 未核验', { exact: true })).toBeVisible()
  await page.goto(`/account/experiences/${f.id}/team-link`)
  await expect(
    page.getByRole('link', { name: '查看并解除独立赛事引用', exact: true }),
  ).toBeVisible()
  await expect(page.locator('form')).toHaveCount(0)
  await page.getByRole('link', { name: '查看并解除独立赛事引用', exact: true }).click()
  await page.getByRole('radio', { name: '解除当前版本的独立赛事引用（旧版本保留）' }).check()
  await page.getByRole('checkbox', { name: '确认本次赛事引用变更并保留旧版本' }).check()
  await page.getByRole('button', { name: '保存赛事引用变更', exact: true }).click()
  await expect(
    page.getByText('赛事引用已保存，生成第 3 版。旧版本保留。', { exact: true }),
  ).toBeVisible()
  await page.getByRole('link', { name: '查看内容历史', exact: true }).click()
  await page.getByRole('link', { name: '查看第 2 版赛事引用', exact: true }).click()
  await expect(page.getByText('用户自述赛事引用 · 未核验', { exact: true })).toBeVisible()
  await expect(page.locator('form')).toHaveCount(0)
  for (const width of [1440, 1280]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({
      path: `output/playwright/experience-event-link-history-${width}.png`,
      fullPage: true,
    })
  }
  const other = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
  try {
    await account(other)
    expect(
      (await other.request.get(`/api/v1/me/experiences/${f.id}/revisions/2/event-link`)).status(),
    ).toBe(404)
    const outsider = await other.newPage()
    await outsider.goto(`/account/experiences/${f.id}/history/2/event-link`)
    await expect(outsider.getByText('未找到可访问的资料', { exact: true })).toBeVisible()
    await expect(outsider.getByText(title, { exact: false })).toHaveCount(0)
  } finally {
    await other.close()
  }
})
test('real event reference conflict and lost response retry preserve exact source and key', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(180000)
  await freshMinute()
  const title = '合成冲突赛事（非真实）-' + randomUUID()
  const f = await fixture(context, browser, { withTeam: false, sourceTitle: title })
  await page.goto(`/account/experiences/${f.id}/event-link`)
  await page.getByLabel('按赛事标题搜索（最多100字）').fill(title)
  await page.getByRole('button', { name: '搜索赛事来源', exact: true }).click()
  await expect(page.locator('input[name=event-source]')).toHaveCount(1)
  await page.locator('input[name=event-source]').check()
  await write(
    context,
    '/me/experiences/' + f.id,
    { expectedVersion: 1, content: { ...f.content, title: '合成另一窗口修改' } },
    'PATCH',
  )
  await page.getByRole('checkbox', { name: '确认本次赛事引用变更并保留旧版本' }).check()
  await page.getByRole('button', { name: '保存赛事引用变更', exact: true }).click()
  await expect(page.getByText(/当前选择已保留/)).toBeVisible()
  await page.getByRole('button', { name: '重新读取赛事引用', exact: true }).click()
  await page.getByRole('button', { name: '确认放弃并重新读取', exact: true }).click()
  await page.locator('input[name=event-source]').check()
  const requests: { key: string | undefined; body: unknown; version: number }[] = []
  await page.route(`**/api/v1/me/experiences/${f.id}/event-link`, async (route) => {
    if (route.request().method() !== 'POST') return route.continue()
    const r = await route.fetch()
    expect(r.status()).toBe(200)
    requests.push({
      key: route.request().headers()['idempotency-key'],
      body: route.request().postDataJSON(),
      version: (await r.json()).data.version,
    })
    if (requests.length === 1) return route.abort('failed')
    return route.fulfill({ response: r })
  })
  await page.getByRole('checkbox', { name: '确认本次赛事引用变更并保留旧版本' }).check()
  await page.getByRole('button', { name: '保存赛事引用变更', exact: true }).click()
  await expect(page.getByText(/保存结果尚未确认/)).toBeVisible()
  await page.getByRole('button', { name: '重试原赛事引用变更', exact: true }).click()
  await expect(
    page.getByText('赛事引用已保存，生成第 3 版。旧版本保留。', { exact: true }),
  ).toBeVisible()
  expect(requests).toHaveLength(2)
  expect(requests[0]!.key).toBeTruthy()
  expect(requests[1]).toEqual(requests[0])
  expect(requests[0]!.body).toEqual({
    expectedVersion: 2,
    action: 'LINK',
    scopeId: String(f.scopeId),
    expectedCompetitionRevisionId: String(f.revisionId),
  })
  const history = await context.request.get(`/api/v1/me/experiences/${f.id}/revisions`)
  expect((await history.json()).data.total).toBe(3)
  await freshMinute()
})
