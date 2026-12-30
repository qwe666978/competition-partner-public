import { expect, test } from '@playwright/test'
import { account, freshMinute, write } from './helpers/experience-source'
test.use({ trace: 'off' })
const content = {
  title: '合成奖项编辑经历（非真实）',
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
    name: '合成原奖项（非真实）',
    levelText: '自述等级',
    awardedOn: '2024-02-29',
  })
  return { id: e.id, award: v.awards[0] }
}
test('real edit preserves identity peers and history while private routes deny other accounts', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(180000)
  await freshMinute()
  const f = await setup(context)
  const before = await write(context, `/me/experiences/${f.id}/awards`, {
    expectedVersion: 2,
    name: '合成另一个奖项（非真实）',
    levelText: '',
    awardedOn: null,
  })
  await page.goto(`/account/experiences/${f.id}/awards`)
  await page.getByRole('link', { name: '修改此奖项', exact: true }).first().click()
  await expect(page.getByRole('heading', { name: '修改私有奖项', exact: true })).toBeVisible()
  await expect(page.getByLabel('奖项名称（必填，最多100字）')).toHaveValue(f.award.name)
  await page.getByLabel('奖项名称（必填，最多100字）').fill('合成修订奖项（非真实）')
  await page.getByLabel('获奖日期（可选）').fill('')
  for (const width of [1440, 1280]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({ path: `output/playwright/award-edit-${width}.png`, fullPage: true })
  }
  await page.getByRole('checkbox', { name: '确认修改此奖项并保留旧版本' }).check()
  await page.getByRole('button', { name: '保存奖项修改', exact: true }).click()
  await expect(
    page.getByText('奖项修改已保存，生成第 4 版。旧版本保留。', { exact: true }),
  ).toBeVisible()
  const saved = (await (await context.request.get(`/api/v1/me/experiences/${f.id}/awards`)).json())
    .data
  expect(saved.awards).toHaveLength(2)
  expect(saved.awards[0].awardId).toBe(f.award.awardId)
  expect(saved.awards[0].createdAt).toBe(f.award.createdAt)
  expect(saved.awards[0].awardedOn).toBeNull()
  expect(saved.awards[1]).toEqual(before.awards[1])
  await page.getByRole('link', { name: '查看内容历史', exact: true }).click()
  await page.getByRole('link', { name: '查看第 3 版奖项', exact: true }).click()
  await expect(page.getByRole('heading', { name: f.award.name, exact: true })).toBeVisible()
  await expect(page.getByRole('link', { name: '修改此奖项', exact: true })).toHaveCount(0)
  for (const width of [1440, 1280]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({
      path: `output/playwright/award-edit-history-${width}.png`,
      fullPage: true,
    })
  }
  const other = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
  try {
    await account(other)
    const p = await other.newPage()
    await p.goto(`/account/experiences/${f.id}/awards/${f.award.awardId}/edit`)
    await expect(p.getByText('未找到可访问的资料', { exact: true })).toBeVisible()
    await expect(p.getByText(f.award.name, { exact: true })).toHaveCount(0)
  } finally {
    await other.close()
  }
})
test('real edit version conflict and lost response recover exact target body and key', async ({
  page,
  context,
}) => {
  test.setTimeout(240000)
  await freshMinute()
  const f = await setup(context)
  await page.goto(`/account/experiences/${f.id}/awards/${f.award.awardId}/edit`)
  await page.getByLabel('奖项名称（必填，最多100字）').fill('合成未提交修改')
  await write(
    context,
    `/me/experiences/${f.id}`,
    { expectedVersion: 2, content: { ...content, title: '合成另一窗口修改' } },
    'PATCH',
  )
  await page.getByRole('checkbox', { name: '确认修改此奖项并保留旧版本' }).check()
  await page.getByRole('button', { name: '保存奖项修改', exact: true }).click()
  await expect(page.getByText(/本页输入已保留/)).toBeVisible()
  await page.getByRole('button', { name: '重新读取当前奖项', exact: true }).click()
  await page.getByRole('button', { name: '确认放弃并重新读取', exact: true }).click()
  await expect(page.getByLabel('奖项名称（必填，最多100字）')).toHaveValue(f.award.name)
  // Creation, initial award, competing edit and conflict consumed four writes.
  await freshMinute()
  await page.getByLabel('奖项名称（必填，最多100字）').fill('合成恢复的修改（非真实）')
  const requests: { key: string | undefined; body: unknown; version: number }[] = []
  await page.route(`**/api/v1/me/experiences/${f.id}/awards/${f.award.awardId}`, async (route) => {
    if (route.request().method() !== 'PATCH') return route.continue()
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
  await page.getByRole('checkbox', { name: '确认修改此奖项并保留旧版本' }).check()
  await page.getByRole('button', { name: '保存奖项修改', exact: true }).click()
  await expect(page.getByText(/保存结果尚未确认/)).toBeVisible()
  await page.getByRole('button', { name: '重试原奖项修改', exact: true }).click()
  await expect(
    page.getByText('奖项修改已保存，生成第 4 版。旧版本保留。', { exact: true }),
  ).toBeVisible()
  expect(requests).toHaveLength(2)
  expect(requests[0]!.key).toBeTruthy()
  expect(requests[1]).toEqual(requests[0])
  expect(requests[0]!.body).toEqual({
    expectedVersion: 3,
    name: '合成恢复的修改（非真实）',
    levelText: '自述等级',
    awardedOn: '2024-02-29',
  })
  const saved = (await (await context.request.get(`/api/v1/me/experiences/${f.id}/awards`)).json())
    .data
  expect(saved.awards).toHaveLength(1)
  expect(saved.awards[0].awardId).toBe(f.award.awardId)
  const history = (
    await (await context.request.get(`/api/v1/me/experiences/${f.id}/revisions`)).json()
  ).data
  expect(history.total).toBe(4)
  await freshMinute()
})
