import { randomUUID } from 'node:crypto'
import { expect, test, type BrowserContext } from '@playwright/test'
test.use({ trace: 'off' })
async function freshMinute() {
  const pause = Math.ceil(Date.now() / 60000) * 60000 - Date.now() + 150
  await new Promise((r) => setTimeout(r, pause))
}
async function write(
  context: BrowserContext,
  path: string,
  data: unknown,
  method = 'POST',
  status = 200,
) {
  const token = (await (await context.request.get('/api/v1/auth/csrf')).json()).data
  const r = await context.request.fetch('/api/v1' + path, {
    method,
    data,
    headers: { [token.headerName]: token.token, 'Idempotency-Key': randomUUID() },
  })
  expect(r.status()).toBe(status)
  return (await r.json()).data
}
async function setup(context: BrowserContext) {
  const email = `synthetic-revision-${randomUUID()}@example.test`,
    password = `Synthetic-${randomUUID()}`
  await write(
    context,
    '/auth/register',
    { email, password, nickname: '合成历史测试（非真实）', ageBand: 'ADULT' },
    'POST',
    201,
  )
  await write(context, '/auth/login', { email, password })
  return write(
    context,
    '/me/experiences',
    {
      title: '合成第一版（非真实参赛）',
      categoryCode: 'TECHNOLOGY',
      roleText: '合成角色',
      resultText: '',
      startDate: null,
      endDate: null,
    },
    'POST',
    201,
  )
}
test('real edit preserves first version and exposes private history', async ({ page, context }) => {
  test.setTimeout(180000)
  await freshMinute()
  const initial = await setup(context)
  await page.goto('/account/experiences/' + initial.id)
  await page.getByRole('link', { name: '修改私有经历', exact: true }).click()
  await page.getByLabel('经历标题（必填，最多100字）').fill('合成第二版（非真实）')
  await page.getByLabel('成果说明（可选，最多2000字）').fill('合成自述成果，不代表真实奖项')
  for (const width of [1440, 1280]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({
      path: `output/playwright/experience-edit-${width}.png`,
      fullPage: true,
    })
  }
  await page.getByRole('checkbox', { name: '确认本次修改并保留旧版本' }).check()
  await page.getByRole('button', { name: '保存修改', exact: true }).click()
  await expect(
    page.getByText('修改已保存，生成第 2 版。旧版本保留。', { exact: true }),
  ).toBeVisible()
  await page.getByRole('link', { name: '查看历史版本', exact: true }).click()
  await expect(
    page.getByRole('heading', { name: '第 2 版 · 合成第二版（非真实）', exact: true }),
  ).toBeVisible()
  await expect(
    page.getByRole('heading', { name: '第 1 版 · 合成第一版（非真实参赛）', exact: true }),
  ).toBeVisible()
  for (const width of [1440, 1280]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({
      path: `output/playwright/experience-history-${width}.png`,
      fullPage: true,
    })
  }
  const list = await context.request.get('/api/v1/me/experiences')
  expect((await list.json()).data.total).toBe(1)
})
test('real stale edit blocks overwrite then lost receipt replays original update', async ({
  page,
  context,
}) => {
  test.setTimeout(180000)
  await freshMinute()
  try {
    const initial = await setup(context),
      path = '/me/experiences/' + initial.id
    await page.goto('/account/experiences/' + initial.id + '/edit')
    await page.getByLabel('经历标题（必填，最多100字）').fill('本页尚未保存')
    const content = {
      title: '另一窗口已保存',
      categoryCode: 'TECHNOLOGY',
      roleText: '合成角色',
      resultText: '',
      startDate: null,
      endDate: null,
    }
    await write(context, path, { expectedVersion: 1, content }, 'PATCH')
    await page.getByRole('checkbox', { name: '确认本次修改并保留旧版本' }).check()
    await page.getByRole('button', { name: '保存修改', exact: true }).click()
    await expect(page.getByText(/当前输入已保留/)).toBeVisible()
    await expect(page.locator('#experience-title')).toHaveValue('本页尚未保存')
    await page.getByRole('button', { name: '重新读取最新版本', exact: true }).click()
    await page.getByRole('button', { name: '确认放弃并重新读取', exact: true }).click()
    await expect(page.locator('#experience-title')).toHaveValue(content.title)
    const requests: { key: string | undefined; body: unknown; version: number }[] = []
    await page.route('**/api/v1' + path, async (route) => {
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
    await page.getByLabel('经历标题（必填，最多100字）').fill('回执丢失后第三版')
    await page.getByRole('checkbox', { name: '确认本次修改并保留旧版本' }).check()
    await page.getByRole('button', { name: '保存修改', exact: true }).click()
    await expect(page.getByText(/保存结果尚未确认/)).toBeVisible()
    await page.getByRole('button', { name: '重试原修改', exact: true }).click()
    await expect(
      page.getByText('修改已保存，生成第 3 版。旧版本保留。', { exact: true }),
    ).toBeVisible()
    expect(requests).toHaveLength(2)
    expect(requests[0]!.key).toBeTruthy()
    expect(requests[1]).toEqual(requests[0])
    const history = await context.request.get('/api/v1' + path + '/revisions')
    expect((await history.json()).data.total).toBe(3)
  } finally {
    await freshMinute()
  } // Reserve a clean quota window for other real scenarios; never disable the limiter.
})
