import { expect, test } from '@playwright/test'
import { account, freshMinute, write } from './helpers/experience-source'
test.use({ trace: 'off' })
const content = {
  title: '合成奖项移除经历（非真实）',
  categoryCode: 'TECHNOLOGY',
  roleText: '',
  resultText: '',
  startDate: null,
  endDate: null,
}
async function setup(context: Parameters<typeof account>[0]) {
  await account(context)
  const e = await write(context, '/me/experiences', content, 'POST', 201)
  const v = await write(context, `/me/experiences/${e.id}/awards`, {
    expectedVersion: 1,
    name: '合成移除目标（非真实）',
    levelText: '自述等级',
    awardedOn: null,
  })
  return { id: e.id, award: v.awards[0] }
}
test('real confirmed removal preserves peer and private history and denies another account', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(180000)
  await freshMinute()
  const f = await setup(context)
  const before = await write(context, `/me/experiences/${f.id}/awards`, {
    expectedVersion: 2,
    name: '合成保留奖项（非真实）',
    levelText: '',
    awardedOn: null,
  })
  await page.goto(`/account/experiences/${f.id}/awards`)
  await page.getByRole('link', { name: '从新版本移除', exact: true }).first().click()
  await expect(page.getByRole('heading', { name: '从新版本移除奖项', exact: true })).toBeVisible()
  await expect(page.getByRole('button', { name: '确认移除此奖项', exact: true })).toBeDisabled()
  for (const width of [1440, 1280]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({ path: `output/playwright/award-remove-${width}.png`, fullPage: true })
  }
  await page.getByRole('checkbox', { name: '我确认仅从新版本移除，旧历史仍保留' }).check()
  await page.getByRole('button', { name: '确认移除此奖项', exact: true }).click()
  await expect(
    page.getByText('已从第 4 版移除该奖项。旧私有历史保留。', { exact: true }),
  ).toBeVisible()
  await expect(page.getByRole('heading', { name: f.award.name, exact: true })).toHaveCount(0)
  const current = (
    await (await context.request.get(`/api/v1/me/experiences/${f.id}/awards`)).json()
  ).data
  expect(current.version).toBe(4)
  expect(current.awards).toEqual([before.awards[1]])
  await page.getByRole('link', { name: '查看移除前的历史奖项', exact: true }).click()
  await expect(page.getByRole('heading', { name: f.award.name, exact: true })).toBeVisible()
  await expect(page.getByRole('link', { name: '从新版本移除', exact: true })).toHaveCount(0)
  await expect(page.getByRole('link', { name: '修改此奖项', exact: true })).toHaveCount(0)
  const historical = (
    await (await context.request.get(`/api/v1/me/experiences/${f.id}/revisions/3/awards`)).json()
  ).data
  expect(historical.awards).toEqual(before.awards)
  for (const width of [1440, 1280]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({
      path: `output/playwright/award-remove-history-${width}.png`,
      fullPage: true,
    })
  }
  const other = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
  try {
    await account(other)
    const p = await other.newPage()
    await p.goto(`/account/experiences/${f.id}/awards/${f.award.awardId}/remove`)
    await expect(p.getByText('未找到可访问的资料', { exact: true })).toBeVisible()
    await expect(p.getByText(f.award.name, { exact: true })).toHaveCount(0)
  } finally {
    await other.close()
  }
})
test('real removal conflict and lost receipt recover exact command without a second revision', async ({
  page,
  context,
}) => {
  test.setTimeout(240000)
  await freshMinute()
  const f = await setup(context)
  await page.goto(`/account/experiences/${f.id}/awards/${f.award.awardId}/remove`)
  await expect(page.getByRole('heading', { name: f.award.name, exact: true })).toBeVisible()
  await write(
    context,
    `/me/experiences/${f.id}`,
    { expectedVersion: 2, content: { ...content, title: '合成并发内容更新' } },
    'PATCH',
  )
  await page.getByRole('checkbox', { name: '我确认仅从新版本移除，旧历史仍保留' }).check()
  await page.getByRole('button', { name: '确认移除此奖项', exact: true }).click()
  await expect(page.getByText(/请重新读取移除目标后核对/)).toBeVisible()
  await page.getByRole('button', { name: '重新读取移除目标', exact: true }).click()
  await page.getByRole('button', { name: '确认放弃并重新读取', exact: true }).click()
  await expect(page.getByText('第 3 版 · 1 项自述奖项。', { exact: true })).toBeVisible()
  await expect(page.getByRole('checkbox')).not.toBeChecked()
  await freshMinute()
  const requests: { key: string | undefined; body: unknown; version: number }[] = []
  await page.route(
    `**/api/v1/me/experiences/${f.id}/awards/${f.award.awardId}/remove`,
    async (route) => {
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
    },
  )
  await page.getByRole('checkbox', { name: '我确认仅从新版本移除，旧历史仍保留' }).check()
  await page.getByRole('button', { name: '确认移除此奖项', exact: true }).click()
  await expect(page.getByText(/移除结果尚未确认/)).toBeVisible()
  await page.getByRole('button', { name: '重试原奖项移除', exact: true }).click()
  await expect(
    page.getByText('已从第 4 版移除该奖项。旧私有历史保留。', { exact: true }),
  ).toBeVisible()
  expect(requests).toHaveLength(2)
  expect(requests[0]!.key).toBeTruthy()
  expect(requests[1]).toEqual(requests[0])
  expect(requests[0]!.body).toEqual({ expectedVersion: 3 })
  const current = (
    await (await context.request.get(`/api/v1/me/experiences/${f.id}/awards`)).json()
  ).data
  expect(current.awards).toEqual([])
  expect(current.version).toBe(4)
  const history = (
    await (await context.request.get(`/api/v1/me/experiences/${f.id}/revisions`)).json()
  ).data
  expect(history.total).toBe(4)
  await freshMinute()
})
