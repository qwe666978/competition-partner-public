import { expect, test, type BrowserContext, type Page } from '@playwright/test'
import { account, write, freshMinute } from './helpers/experience-source'

test.use({ trace: 'off', actionTimeout: 20000 })
const enableLabel = '准备此版本的公开授权（当前仅本人预览）'
const confirmation = '我已核对此版本和字段，确认保存本次选择'
async function fixture(context: BrowserContext) {
  await account(context)
  return write(
    context,
    '/me/experiences',
    {
      title: '合成私有预览经历（非真实参赛或获奖）',
      categoryCode: 'TECHNOLOGY',
      roleText: '<img src=x onerror=alert(1)>合成角色',
      resultText: '未选择的私有成果不得展示',
      startDate: '2026-01-02',
      endDate: null,
    },
    'POST',
    201,
  )
}
async function capture(page: Page, name: string) {
  for (const width of [1280, 1440]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    expect(
      await page.locator('.publication-choice').evaluateAll((labels) =>
        labels.every((label) => {
          const input = label.querySelector('input')
          return (
            !!input && input.getBoundingClientRect().left - label.getBoundingClientRect().left <= 16
          )
        }),
      ),
    ).toBe(true)
    await page.screenshot({
      path: `output/playwright/publication-${name}-${width}.png`,
      fullPage: true,
    })
  }
}
async function save(page: Page) {
  await page.getByRole('checkbox', { name: confirmation, exact: true }).check()
  await page.getByRole('button', { name: '保存本版设置', exact: true }).click()
}
async function reread(page: Page) {
  await page.getByRole('button', { name: '重新读取设置与预览', exact: true }).click()
}
test('real private choices, minimal text preview, explicit close and cross-account isolation', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(240000)
  await freshMinute()
  const item = await fixture(context)
  await write(context, `/me/experiences/${item.id}/awards`, {
    expectedVersion: 1,
    name: '合成自述奖项（未认证）',
    levelText: '',
    awardedOn: null,
  })
  await page.goto('/account/experiences/' + item.id)
  await page
    .getByRole('navigation', { name: '经历管理' })
    .getByRole('link', { name: '设置与私有预览', exact: true })
    .click()
  await expect(page.getByRole('heading', { name: '发布设置与私有预览', exact: true })).toBeVisible()
  await expect(page.getByText('暂无有效预览。', { exact: false })).toBeVisible()
  for (const checkbox of await page.getByRole('checkbox').all())
    await expect(checkbox).not.toBeChecked()
  await capture(page, 'settings')
  await page.getByRole('checkbox', { name: enableLabel, exact: true }).check()
  for (const name of ['角色', '开始日期', '奖项'])
    await page.getByRole('checkbox', { name, exact: true }).check()
  await save(page)
  await expect(page.getByText(/保存回执已确认/)).toBeVisible()
  await reread(page)
  await expect(page.getByText(item.roleText, { exact: true })).toBeVisible()
  await expect(page.locator('.publication-preview img')).toHaveCount(0)
  await expect(page.getByText('未选择的私有成果不得展示', { exact: true })).toHaveCount(0)
  await expect(page.getByText('合成自述奖项（未认证）', { exact: true })).toBeVisible()
  await capture(page, 'preview')
  const path = `/me/experiences/${item.id}/publication-settings`
  let settings = (await (await context.request.get('/api/v1' + path)).json()).data
  expect(settings).toMatchObject({
    version: 1,
    contentVersion: 2,
    publicAvailable: false,
    state: 'PREPARED',
  })
  expect(
    (await (await context.request.get(`/api/v1/me/experiences/${item.id}`)).json()).data.visibility,
  ).toBe('PRIVATE')
  await page.getByRole('checkbox', { name: enableLabel, exact: true }).uncheck()
  await save(page)
  await expect(page.getByText(/保存回执已确认/)).toBeVisible()
  await reread(page)
  await expect(page.getByText('暂无有效预览。', { exact: false })).toBeVisible()
  settings = (await (await context.request.get('/api/v1' + path)).json()).data
  expect(settings).toMatchObject({
    version: 2,
    enabled: false,
    state: 'DISABLED',
    fields: ['ROLE', 'START_DATE', 'AWARDS'],
  })
  const other = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
  try {
    await account(other)
    const otherPage = await other.newPage()
    await otherPage.goto(`/account/experiences/${item.id}/publication`)
    await expect(otherPage.getByText('未找到可访问的资料', { exact: true })).toBeVisible()
    expect(await otherPage.content()).not.toContain(item.title)
    expect((await other.request.get('/api/v1' + path + '/preview')).status()).toBe(404)
  } finally {
    await other.close()
  }
})

test('real stale-version conflict and committed-but-lost receipt replay keep exact command', async ({
  page,
  context,
}) => {
  test.setTimeout(240000)
  await freshMinute()
  const item = await fixture(context),
    path = `/me/experiences/${item.id}/publication-settings`
  await write(context, path, {
    expectedVersion: 0,
    expectedContentVersion: 1,
    enabled: true,
    fields: ['ROLE'],
    policyVersion: 'RESUME_PUBLICATION_V1',
    consentAccepted: true,
  })
  await page.goto(`/account/experiences/${item.id}/publication`)
  await expect(page.getByText(item.roleText, { exact: true })).toBeVisible()
  await page.getByRole('checkbox', { name: '成果', exact: true }).check()
  await write(
    context,
    `/me/experiences/${item.id}`,
    {
      expectedVersion: 1,
      content: {
        title: '另一窗口生成新版（合成数据）',
        categoryCode: 'TECHNOLOGY',
        roleText: '新版合成角色',
        resultText: '新版合成成果',
        startDate: null,
        endDate: null,
      },
    },
    'PATCH',
  )
  await save(page)
  await expect(page.getByText(/请重新读取后核对/)).toBeVisible()
  await expect(page.getByRole('button', { name: '保存本版设置', exact: true })).toBeDisabled()
  await reread(page)
  await page.getByRole('button', { name: '确认放弃并重新读取', exact: true }).click()
  await expect(page.getByText(/原设置绑定第 1 版，现已暂停/)).toBeVisible()
  await expect(page.getByText(item.roleText, { exact: true })).toHaveCount(0)
  await capture(page, 'stale')
  await freshMinute()
  const attempts: { key: string | undefined; body: unknown; receipt: unknown }[] = []
  await page.route('**/api/v1' + path, async (route) => {
    if (route.request().method() !== 'POST') return route.continue()
    const response = await route.fetch()
    expect(response.status()).toBe(200)
    attempts.push({
      key: route.request().headers()['idempotency-key'],
      body: route.request().postDataJSON(),
      receipt: (await response.json()).data,
    })
    if (attempts.length === 1) return route.abort('failed')
    return route.fulfill({ response })
  })
  try {
    await page.getByRole('checkbox', { name: '成果', exact: true }).check()
    await save(page)
    await expect(page.getByText(/原保存请求已冻结/)).toBeVisible()
    await expect(page.getByRole('checkbox', { name: enableLabel, exact: true })).toBeDisabled()
    await expect(page.getByRole('checkbox', { name: '成果', exact: true })).toBeDisabled()
    await page.getByRole('button', { name: '重试原请求', exact: true }).click()
    await expect(page.getByText(/保存回执已确认/)).toBeVisible()
    expect(attempts).toHaveLength(2)
    expect(attempts[0]!.key).toBeTruthy()
    expect(attempts[1]).toEqual(attempts[0])
    await reread(page)
    await expect(page.getByText('新版合成成果', { exact: true })).toBeVisible()
    expect((await (await context.request.get('/api/v1' + path)).json()).data).toMatchObject({
      version: 2,
      contentVersion: 2,
      state: 'PREPARED',
      publicAvailable: false,
    })
  } finally {
    await page.unrouteAll({ behavior: 'wait' })
  }
})
