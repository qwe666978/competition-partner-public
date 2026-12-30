import { test, expect, type BrowserContext, type Page } from '@playwright/test'
import { account, write, freshMinute } from './helpers/experience-source'
test.use({ trace: 'off', actionTimeout: 20000 })
const profileConfirm = '我了解游客可见及关闭范围，确认本次公开页设置'
const entryConfirm = '我已核对当前版本、字段和操作范围'
async function fixture(context: BrowserContext) {
  await account(context)
  const item = await write(
    context,
    '/me/experiences',
    {
      title: '合成公开经历（非真实参赛）',
      categoryCode: 'TECHNOLOGY',
      roleText: '<img src=x onerror=alert(1)>合成角色',
      resultText: '未授权的私有成果',
      startDate: null,
      endDate: null,
    },
    'POST',
    201,
  )
  await write(context, `/me/experiences/${item.id}/publication-settings`, {
    expectedVersion: 0,
    expectedContentVersion: 1,
    enabled: true,
    fields: ['ROLE'],
    policyVersion: 'RESUME_PUBLICATION_V1',
    consentAccepted: true,
  })
  return item
}
async function capture(page: Page, name: string) {
  for (const width of [1280, 1440]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({
      path: `output/playwright/public-resume-${name}-${width}.png`,
      fullPage: true,
    })
  }
}
async function saveProfile(page: Page) {
  await page.getByRole('checkbox', { name: profileConfirm, exact: true }).check()
  await page.getByRole('button', { name: '保存公开页设置', exact: true }).click()
  await expect(page.getByText(/保存回执已确认/)).toBeVisible()
}
async function entryAction(page: Page, publish: boolean) {
  await page.getByRole('checkbox', { name: entryConfirm, exact: true }).check()
  await page
    .getByRole('button', { name: publish ? '确认发布此版本' : '确认撤回此经历', exact: true })
    .click()
}
test('real owner enables, publishes, closes, reopens and withdraws while guests see only authorized fields', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(240000)
  await freshMinute()
  const item = await fixture(context)
  const visitor = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
  try {
    await page.goto('/account/resume-publication')
    await expect(page.getByLabel('公开名（开启时必填，最多40字）')).toHaveValue('')
    await page.getByLabel('公开名（开启时必填，最多40字）').fill('合成公开名（独立填写）')
    await page.getByRole('checkbox', { name: '允许游客访问我的公开履历页', exact: true }).focus()
    await page.keyboard.press('Space')
    await capture(page, 'profile')
    await saveProfile(page)
    await page.getByRole('button', { name: '重新读取公开页设置', exact: true }).click()
    const profile = (await (await context.request.get('/api/v1/me/resume-publication')).json()).data
    await expect(
      page.getByRole('link', { name: '查看当前游客履历页', exact: true }),
    ).toHaveAttribute('href', `/resumes/${profile.publicId}`)
    await page.goto(`/account/experiences/${item.id}/publish`)
    await expect(page.getByText('本次读取：尚未发布', { exact: true })).toBeVisible()
    await capture(page, 'confirm')
    await entryAction(page, true)
    await expect(page.getByText(/发布回执已确认/)).toBeVisible()
    const guestPage = await visitor.newPage()
    await guestPage.goto(`/resumes/${profile.publicId}`)
    await expect(guestPage.getByText(item.roleText, { exact: true })).toBeVisible()
    await expect(guestPage.getByText('未授权的私有成果', { exact: true })).toHaveCount(0)
    await expect(guestPage.locator('.resume-content img')).toHaveCount(0)
    expect(await guestPage.locator('head meta[name=robots]').getAttribute('content')).toContain(
      'noindex',
    )
    expect(await guestPage.content()).not.toContain('合成关联用户（非真实）')
    await capture(guestPage, 'visitor')
    await page.goto('/account/resume-publication')
    await page.getByRole('checkbox', { name: '允许游客访问我的公开履历页', exact: true }).uncheck()
    await saveProfile(page)
    await guestPage.getByRole('button', { name: '重新读取公开内容', exact: true }).click()
    await expect(guestPage.getByText('未找到可访问的资料', { exact: true })).toBeVisible()
    await expect(guestPage.getByText(item.roleText, { exact: true })).toHaveCount(0)
    await freshMinute()
    await page.getByRole('button', { name: '重新读取公开页设置', exact: true }).click()
    await page.getByRole('checkbox', { name: '允许游客访问我的公开履历页', exact: true }).check()
    await saveProfile(page)
    await guestPage.reload()
    await expect(guestPage.getByText(/当前没有可展示的公开经历/)).toBeVisible()
    await page.goto(`/account/experiences/${item.id}/publish`)
    await page.getByLabel('本次操作').selectOption('publish')
    await entryAction(page, true)
    await expect(page.getByText(/发布回执已确认/)).toBeVisible()
    await guestPage.getByRole('button', { name: '重新读取公开内容', exact: true }).click()
    await expect(guestPage.getByText(item.roleText, { exact: true })).toBeVisible()
    await page.getByRole('button', { name: '重新读取发布状态', exact: true }).click()
    await entryAction(page, false)
    await expect(page.getByText(/撤回回执已确认/)).toBeVisible()
    await guestPage.getByRole('button', { name: '重新读取公开内容', exact: true }).click()
    await expect(guestPage.getByText(/当前没有可展示的公开经历/)).toBeVisible()
    await capture(guestPage, 'empty')
    const other = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
    try {
      await account(other)
      const otherPage = await other.newPage()
      await otherPage.goto(`/account/experiences/${item.id}/publish`)
      await expect(otherPage.getByText('未找到可访问的资料', { exact: true })).toBeVisible()
      expect(await otherPage.content()).not.toContain(item.title)
    } finally {
      await other.close()
    }
  } finally {
    await visitor.close()
  }
})

test('real settings conflict and committed-but-lost publication receipt preserve exact retry', async ({
  page,
  context,
}) => {
  test.setTimeout(240000)
  await freshMinute()
  const item = await fixture(context)
  await write(context, '/me/resume-publication', {
    expectedVersion: 0,
    publicName: '合成恢复测试',
    enabled: true,
    policyVersion: 'PUBLIC_RESUME_V1',
    consentAccepted: true,
  })
  await page.goto(`/account/experiences/${item.id}/publish`)
  await expect(page.getByText('本次读取：尚未发布', { exact: true })).toBeVisible()
  await write(context, `/me/experiences/${item.id}/publication-settings`, {
    expectedVersion: 1,
    expectedContentVersion: 1,
    enabled: true,
    fields: ['ROLE', 'RESULT'],
    policyVersion: 'RESUME_PUBLICATION_V1',
    consentAccepted: true,
  })
  await entryAction(page, true)
  await expect(page.getByText(/请重新读取后核对/)).toBeVisible()
  await expect(page.getByRole('button', { name: '确认发布此版本', exact: true })).toBeDisabled()
  await page.getByRole('button', { name: '重新读取发布状态', exact: true }).click()
  await expect(page.getByText('本次读取：尚未发布', { exact: true })).toBeVisible()
  await freshMinute()
  const attempts: { key: string | undefined; body: unknown; receipt: unknown }[] = []
  await page.route(`**/api/v1/me/experiences/${item.id}/publication`, async (route) => {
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
    await entryAction(page, true)
    await expect(page.getByText(/结果尚未确认/)).toBeVisible()
    await expect(page.getByLabel('本次操作')).toBeDisabled()
    await page.getByRole('button', { name: '重试原请求', exact: true }).click()
    await expect(page.getByText(/发布回执已确认/)).toBeVisible()
    expect(attempts).toHaveLength(2)
    expect(attempts[0]!.key).toBeTruthy()
    expect(attempts[1]).toEqual(attempts[0])
    await page.getByRole('button', { name: '重新读取发布状态', exact: true }).click()
    await expect(page.getByText('本次读取：当前版本已公开', { exact: true })).toBeVisible()
    expect(
      (await (await context.request.get(`/api/v1/me/experiences/${item.id}/publication`)).json())
        .data.version,
    ).toBe(1)
  } finally {
    await page.unrouteAll({ behavior: 'wait' })
  }
})
