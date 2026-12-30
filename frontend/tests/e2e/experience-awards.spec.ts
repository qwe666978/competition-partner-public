import { expect, test } from '@playwright/test'
import { account, freshMinute, write } from './helpers/experience-source'
test.use({ trace: 'off' })
const content = {
  title: '合成奖项所属经历（非真实）',
  categoryCode: 'TECHNOLOGY',
  roleText: '自述角色',
  resultText: '',
  startDate: null,
  endDate: null,
}
test('real private award survives content revision and historical views deny other accounts', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(180000)
  await freshMinute()
  await account(context)
  const experience = await write(context, '/me/experiences', content, 'POST', 201)
  await page.goto('/account/experiences/' + experience.id)
  await page
    .getByRole('navigation', { name: '经历管理' })
    .getByRole('link', { name: '私有奖项', exact: true })
    .click()
  await expect(
    page.getByText('该版本尚未填写奖项，不代表没有获奖经历。', { exact: true }),
  ).toBeVisible()
  await page.getByLabel('奖项名称（必填，最多100字）').fill('合成奖项（非真实获奖）')
  await page.getByLabel('等级说明（可选，最多100字）').fill('自述等级，不是平台核验')
  await page.getByLabel('获奖日期（可选）').fill('2024-02-29')
  await page.getByRole('checkbox', { name: '确认新增自述奖项并保留旧版本' }).check()
  await page.getByRole('button', { name: '保存自述奖项', exact: true }).click()
  await expect(
    page.getByText('奖项已保存，生成第 2 版。旧版本保留。', { exact: true }),
  ).toBeVisible()
  const saved = (
    await (await context.request.get(`/api/v1/me/experiences/${experience.id}/awards`)).json()
  ).data
  await write(
    context,
    '/me/experiences/' + experience.id,
    { expectedVersion: 2, content: { ...content, title: '合成内容修订，奖项保留' } },
    'PATCH',
  )
  await page.goto(`/account/experiences/${experience.id}/awards`)
  await expect(page.getByText('用户自述奖项 · 未核验', { exact: true })).toBeVisible()
  const current = (
    await (await context.request.get(`/api/v1/me/experiences/${experience.id}/awards`)).json()
  ).data
  expect(current.version).toBe(3)
  expect(current.awards).toEqual(saved.awards)
  for (const width of [1440, 1280]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({
      path: `output/playwright/experience-awards-${width}.png`,
      fullPage: true,
    })
  }
  await page.getByRole('link', { name: '查看内容历史', exact: true }).click()
  await page.getByRole('link', { name: '查看第 2 版奖项', exact: true }).click()
  await expect(page.getByRole('heading', { name: '历史版本奖项', exact: true })).toBeVisible()
  await expect(
    page.getByRole('heading', { name: '合成奖项（非真实获奖）', exact: true }),
  ).toBeVisible()
  await expect(page.locator('form')).toHaveCount(0)
  for (const width of [1440, 1280]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({
      path: `output/playwright/experience-awards-history-${width}.png`,
      fullPage: true,
    })
  }
  await page.goto(`/account/experiences/${experience.id}/history/1/awards`)
  await expect(
    page.getByText('该版本尚未填写奖项，不代表没有获奖经历。', { exact: true }),
  ).toBeVisible()
  const other = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
  try {
    await account(other)
    expect(
      (
        await other.request.get(`/api/v1/me/experiences/${experience.id}/revisions/2/awards`)
      ).status(),
    ).toBe(404)
    const outsider = await other.newPage()
    await outsider.goto(`/account/experiences/${experience.id}/history/2/awards`)
    await expect(outsider.getByText('未找到可访问的资料', { exact: true })).toBeVisible()
    await expect(outsider.getByText('合成奖项（非真实获奖）', { exact: true })).toHaveCount(0)
  } finally {
    await other.close()
  }
})
test('real award conflict and lost receipt recover exact original command once', async ({
  page,
  context,
}) => {
  test.setTimeout(180000)
  await freshMinute()
  await account(context)
  const experience = await write(context, '/me/experiences', content, 'POST', 201)
  await page.goto(`/account/experiences/${experience.id}/awards`)
  await page.getByLabel('奖项名称（必填，最多100字）').fill('合成冲突奖项（非真实）')
  await write(
    context,
    '/me/experiences/' + experience.id,
    { expectedVersion: 1, content: { ...content, title: '合成另一窗口修改' } },
    'PATCH',
  )
  await page.getByRole('checkbox', { name: '确认新增自述奖项并保留旧版本' }).check()
  await page.getByRole('button', { name: '保存自述奖项', exact: true }).click()
  await expect(page.getByText(/本页输入已保留/)).toBeVisible()
  await expect(page.getByLabel('奖项名称（必填，最多100字）')).toHaveValue('合成冲突奖项（非真实）')
  await page.getByRole('button', { name: '重新读取奖项', exact: true }).click()
  await page.getByRole('button', { name: '确认放弃并重新读取', exact: true }).click()
  await expect(page.getByLabel('奖项名称（必填，最多100字）')).toHaveValue('')
  await page.getByLabel('奖项名称（必填，最多100字）').fill('合成恢复奖项（非真实）')
  const requests: { key: string | undefined; body: unknown; version: number }[] = []
  await page.route(`**/api/v1/me/experiences/${experience.id}/awards`, async (route) => {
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
  await page.getByRole('checkbox', { name: '确认新增自述奖项并保留旧版本' }).check()
  await page.getByRole('button', { name: '保存自述奖项', exact: true }).click()
  await expect(page.getByText(/保存结果尚未确认/)).toBeVisible()
  await page.getByRole('button', { name: '重试原奖项新增', exact: true }).click()
  await expect(
    page.getByText('奖项已保存，生成第 3 版。旧版本保留。', { exact: true }),
  ).toBeVisible()
  expect(requests).toHaveLength(2)
  expect(requests[0]!.key).toBeTruthy()
  expect(requests[1]).toEqual(requests[0])
  expect(requests[0]!.body).toEqual({
    expectedVersion: 2,
    name: '合成恢复奖项（非真实）',
    levelText: '',
    awardedOn: null,
  })
  const saved = (
    await (await context.request.get(`/api/v1/me/experiences/${experience.id}/awards`)).json()
  ).data
  expect(saved.awards).toHaveLength(1)
  const history = (
    await (await context.request.get(`/api/v1/me/experiences/${experience.id}/revisions`)).json()
  ).data
  expect(history.total).toBe(3)
  await freshMinute()
})
