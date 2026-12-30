import { expect, test } from '@playwright/test'
import { account, closeTeam, fixture, freshMinute, write } from './helpers/experience-source'
test.use({ trace: 'off' })
test('real link unlink and historical membership snapshot stay private', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(180000)
  await freshMinute()
  const f = await fixture(context, browser)
  try {
    await page.goto('/account/experiences/' + f.id)
    await page
      .getByRole('navigation', { name: '经历管理' })
      .getByRole('link', { name: '团队关联', exact: true })
      .click()
    await expect(page.getByRole('heading', { name: '关联本人团队', exact: true })).toBeVisible()
    await expect(page.getByText('合成私有队名不应暴露')).toHaveCount(0)
    await page.locator('input[type=radio]').first().check()
    for (const width of [1440, 1280]) {
      await page.setViewportSize({ width, height: 1000 })
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
        true,
      )
      await page.screenshot({
        path: `output/playwright/experience-team-link-${width}.png`,
        fullPage: true,
      })
    }
    await page.getByRole('checkbox', { name: '确认本次关联变更并保留旧版本' }).check()
    await page.getByRole('button', { name: '保存关联变更', exact: true }).click()
    await expect(
      page.getByText('团队关联已保存，生成第 2 版。旧版本保留。', { exact: true }),
    ).toBeVisible()
    await expect(page.getByText('站内成员关系记录', { exact: true })).toBeVisible()
    await page.goto('/account/experiences/' + f.id + '/event-link')
    await expect(page.getByRole('link', { name: '查看并解除团队关联', exact: true })).toBeVisible()
    await expect(page.locator('form')).toHaveCount(0)
    await closeTeam(context, f.teamId)
    await page.goto('/account/experiences/' + f.id + '/team-link')
    await page.getByRole('radio', { name: '解除当前版本的团队关联（旧版本保留）' }).check()
    await page.getByRole('checkbox', { name: '确认本次关联变更并保留旧版本' }).check()
    await page.getByRole('button', { name: '保存关联变更', exact: true }).click()
    await expect(
      page.getByText('团队关联已保存，生成第 3 版。旧版本保留。', { exact: true }),
    ).toBeVisible()
    await page.getByRole('link', { name: '查看内容历史', exact: true }).click()
    await page.getByRole('link', { name: '查看第 2 版团队关联', exact: true }).click()
    await expect(page.getByText('站内成员关系记录', { exact: true })).toBeVisible()
    await expect(page.getByRole('button', { name: '保存关联变更', exact: true })).toHaveCount(0)
    for (const width of [1440, 1280]) {
      await page.setViewportSize({ width, height: 1000 })
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
        true,
      )
      await page.screenshot({
        path: `output/playwright/experience-team-link-history-${width}.png`,
        fullPage: true,
      })
    }
    const other = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
    try {
      await account(other)
      expect(
        (await other.request.get(`/api/v1/me/experiences/${f.id}/revisions/2/team-link`)).status(),
      ).toBe(404)
      const outsider = await other.newPage()
      await outsider.goto(`/account/experiences/${f.id}/history/2/team-link`)
      await expect(outsider.getByText('未找到可访问的资料', { exact: true })).toBeVisible()
      await expect(outsider.getByText('合成关联赛事（非真实）', { exact: true })).toHaveCount(0)
    } finally {
      await other.close()
    }
  } finally {
    await closeTeam(context, f.teamId)
  }
})
test('real link conflict and lost response recover original operation only', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(180000)
  await freshMinute()
  const f = await fixture(context, browser)
  try {
    await page.goto('/account/experiences/' + f.id + '/team-link')
    await page.locator('input[type=radio]').first().check()
    await write(
      context,
      '/me/experiences/' + f.id,
      { expectedVersion: 1, content: { ...f.content, title: '合成另一窗口修改' } },
      'PATCH',
    )
    await page.getByRole('checkbox', { name: '确认本次关联变更并保留旧版本' }).check()
    await page.getByRole('button', { name: '保存关联变更', exact: true }).click()
    await expect(page.getByText(/当前选择已保留/)).toBeVisible()
    await page.getByRole('button', { name: '重新读取关联', exact: true }).click()
    await page.getByRole('button', { name: '确认放弃并重新读取', exact: true }).click()
    await page.locator('input[type=radio]').first().check()
    const requests: { key: string | undefined; body: unknown; version: number }[] = []
    await page.route('**/api/v1/me/experiences/' + f.id + '/team-link', async (route) => {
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
    await page.getByRole('checkbox', { name: '确认本次关联变更并保留旧版本' }).check()
    await page.getByRole('button', { name: '保存关联变更', exact: true }).click()
    await expect(page.getByText(/保存结果尚未确认/)).toBeVisible()
    await page.getByRole('button', { name: '重试原关联变更', exact: true }).click()
    await expect(
      page.getByText('团队关联已保存，生成第 3 版。旧版本保留。', { exact: true }),
    ).toBeVisible()
    expect(requests).toHaveLength(2)
    expect(requests[0]!.key).toBeTruthy()
    expect(requests[1]).toEqual(requests[0])
    const history = await context.request.get(`/api/v1/me/experiences/${f.id}/revisions`)
    expect((await history.json()).data.total).toBe(3)
  } finally {
    await closeTeam(context, f.teamId)
    await freshMinute()
  }
})
