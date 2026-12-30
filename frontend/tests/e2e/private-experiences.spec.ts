import { openAccountModule } from './helpers/account-navigation'
import { randomUUID } from 'node:crypto'
import { expect, test, type BrowserContext } from '@playwright/test'
test.use({ trace: 'off' })
async function account(context: BrowserContext) {
  const email = `synthetic-resume-${randomUUID()}@example.test`,
    password = `Synthetic-${randomUUID()}`
  async function post(path: string, data: unknown) {
    const token = (await (await context.request.get('/api/v1/auth/csrf')).json()).data
    return context.request.post('/api/v1' + path, {
      data,
      headers: { [token.headerName]: token.token },
    })
  }
  expect(
    (
      await post('/auth/register', {
        email,
        password,
        nickname: '合成履历用户（非真实）',
        ageBand: 'ADULT',
      })
    ).status(),
  ).toBe(201)
  expect((await post('/auth/login', { email, password })).status()).toBe(200)
}
test('real private create list detail and other-account denial', async ({
  page,
  context,
  browser,
}) => {
  await account(context)
  await page.goto('/account')
  await openAccountModule(page, '履历与评价')
  await expect(page.getByText('还没有自填经历', { exact: true })).toBeVisible()
  await page.getByRole('link', { name: '新增私有经历', exact: true }).first().click()
  await page.getByLabel('经历标题（必填，最多100字）').fill('合成经历（非真实参赛）')
  await page.getByLabel('竞赛领域（必选）').selectOption('ARTS')
  await page.getByLabel('开始日期（可选）').fill('2026-01-01')
  await page.getByLabel('担任角色（可选，最多200字）').fill('合成设计角色')
  await page
    .getByLabel('成果说明（可选，最多2000字）')
    .fill('合成自述，非真实奖项\n<img src=x onerror=alert(1)>')
  for (const width of [1440, 1280]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({
      path: `output/playwright/private-experience-create-${width}.png`,
      fullPage: true,
    })
  }
  await page.getByRole('checkbox', { name: '确认内容无误，保存为私有经历' }).check()
  await page.getByRole('button', { name: '保存私有经历', exact: true }).click()
  await expect(page.getByText('私有经历已保存。仅自己可见。', { exact: true })).toBeVisible()
  await page.getByRole('link', { name: '查看已保存经历', exact: true }).click()
  await expect(page.getByText('合成设计角色', { exact: true })).toBeVisible()
  await expect(page.locator('article img')).toHaveCount(0)
  const id = page.url().split('/').pop()!
  for (const width of [1440, 1280]) {
    await page.setViewportSize({ width, height: 1000 })
    await page.screenshot({
      path: `output/playwright/private-experience-detail-${width}.png`,
      fullPage: true,
    })
  }
  await page.getByRole('link', { name: '我的私有经历', exact: true }).click()
  await expect(
    page.getByText('共 1 条 · 按记录时间从新到旧排列。材料状态仅指整条经历，奖项单独审核。', {
      exact: true,
    }),
  ).toBeVisible()
  await expect(page.getByText('当前未公开', { exact: true })).toBeVisible()
  await expect(
    page.getByRole('link', { name: '合成经历（非真实参赛）', exact: true }),
  ).toHaveAttribute('href', '/account/experiences/' + id)
  for (const width of [1440, 1280]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({
      path: `output/playwright/private-experience-list-${width}.png`,
      fullPage: true,
    })
  }
  const other = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
  try {
    await account(other)
    const denied = await other.request.get('/api/v1/me/experiences/' + id)
    expect(denied.status()).toBe(404)
    const outsider = await other.newPage()
    await outsider.goto('/account/experiences/' + id)
    await expect(outsider.getByText('未找到可访问的资料', { exact: true })).toBeVisible()
    await expect(outsider.locator('article')).toHaveCount(0)
  } finally {
    await other.close()
  }
})
test('lost receipt replays same request once without creating duplicate', async ({
  page,
  context,
}) => {
  await account(context)
  const requests: { key: string | undefined; body: unknown; id: string }[] = []
  await page.route('**/api/v1/me/experiences', async (route) => {
    if (route.request().method() !== 'POST') return route.continue()
    const response = await route.fetch()
    expect(response.status()).toBe(201)
    const data = (await response.json()).data
    requests.push({
      key: route.request().headers()['idempotency-key'],
      body: route.request().postDataJSON(),
      id: data.id,
    })
    if (requests.length === 1) return route.abort('failed')
    return route.fulfill({ response })
  })
  await page.goto('/account/experiences/new')
  await page.getByLabel('经历标题（必填，最多100字）').fill('合成回执丢失测试（非真实）')
  await page.getByLabel('竞赛领域（必选）').selectOption('SPORTS')
  await page.getByRole('checkbox', { name: '确认内容无误，保存为私有经历' }).check()
  await page.getByRole('button', { name: '保存私有经历', exact: true }).click()
  await expect(page.getByText(/保存结果尚未确认/)).toBeVisible()
  await expect(page.locator('#experience-title')).toBeDisabled()
  await page.getByRole('button', { name: '重试原保存', exact: true }).click()
  await expect(page.getByRole('link', { name: '查看已保存经历' })).toBeVisible()
  expect(requests).toHaveLength(2)
  expect(requests[0]!.key).toBeTruthy()
  expect(requests[1]).toEqual(requests[0])
  const response = await context.request.get('/api/v1/me/experiences')
  expect(response.status()).toBe(200)
  expect((await response.json()).data.total).toBe(1)
})
