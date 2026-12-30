import { randomUUID } from 'node:crypto'
import { expect, test, type Page } from '@playwright/test'
import { openAccountSetting } from './helpers/account-navigation'
test.use({ trace: 'off' })
const path = '/account/personal-cooperation',
  endpoint = '/api/v1/me/cooperation-preference'
const mode = (p: Page) => p.locator('#personal-cooperation-mode')
const use = (p: Page) => p.locator('#personal-cooperation-use')
const display = (p: Page) => p.locator('#personal-cooperation-display')
const confirm = (p: Page) => p.locator('#personal-cooperation-confirm')
async function read(p: Page, url = '/me/cooperation-preference') {
  const response = await p.request.get('/api/v1' + url)
  expect(response.status(), await response.text()).toBe(200)
  return (await response.json()).data
}
async function account(p: Page) {
  const email = 'personal-cooperation-ui-' + randomUUID() + '@example.invalid',
    password = 'Synthetic-' + randomUUID()
  await p.goto('/register')
  await p.getByLabel('昵称', { exact: false }).fill('合成个人方式测试（非真实）')
  await p.getByLabel('邮箱', { exact: false }).fill(email)
  await p.getByLabel('密码', { exact: false }).fill(password)
  await p.getByText('我已满 18 岁，了解当前仅为本地测试版本', { exact: true }).click()
  await p.getByRole('button', { name: '创建账号', exact: true }).click()
  await expect(p).toHaveURL(/\/login\?registered=1/)
  await p.getByLabel('邮箱', { exact: false }).fill(email)
  await p.getByLabel('密码', { exact: false }).fill(password)
  await p.getByRole('button', { name: '登录', exact: true }).click()
  await expect(p).toHaveURL(/\/account$/)
  await openAccountSetting(p, '合作资料', '个人合作方式')
  await expect(mode(p)).toBeVisible()
}
async function freshMinute() {
  const pause = Math.ceil(Date.now() / 60000) * 60000 - Date.now() + 150
  test.info().annotations.push({
    type: 'rate-limit-pacing',
    description: `wait ${pause}ms; original 5 writes/minute unchanged`,
  })
  await new Promise((resolve) => setTimeout(resolve, pause))
}
async function save(p: Page, expected = 200) {
  await confirm(p).check()
  const pending = p.waitForResponse(
    (r) => new URL(r.url()).pathname === endpoint && r.request().method() === 'PUT',
  )
  await p.getByRole('button', { name: '保存个人合作方式', exact: true }).click()
  const response = await pending
  expect(response.status(), await response.text()).toBe(expected)
  return response
}
async function reloadChoice(p: Page) {
  await p.getByRole('button', { name: '读取服务器状态', exact: true }).click()
  await p.getByRole('button', { name: '确认放弃并重新读取', exact: true }).click()
}
test('real personal choice, separate grants and revocation persist without changing older settings', async ({
  page,
}) => {
  test.setTimeout(120000)
  await freshMinute()
  await account(page)
  const urls = [
    '/me',
    '/me/matching-profile',
    '/me/matching-consent',
    '/me/discovery-settings',
    '/me/invitation-settings',
  ]
  const before = await Promise.all(urls.map((url) => read(page, url)))
  expect(await read(page)).toEqual({
    version: 0,
    mode: 'UNKNOWN',
    useForMatching: false,
    displaySummary: false,
  })
  await expect(mode(page)).toHaveValue('UNKNOWN')
  await expect(use(page)).not.toBeChecked()
  await expect(display(page)).not.toBeChecked()
  await mode(page).selectOption('BOTH_ACCEPTED')
  await expect(page.getByRole('button', { name: '保存个人合作方式', exact: true })).toBeDisabled()
  const saved = await save(page)
  expect(saved.request().postDataJSON()).toEqual({
    expectedVersion: 0,
    mode: 'BOTH_ACCEPTED',
    useForMatching: false,
    displaySummary: false,
  })
  await expect(page.getByText('已保存选择：线上线下都接受', { exact: true })).toBeVisible()
  await display(page).check()
  await expect(use(page)).not.toBeChecked()
  await expect(page.getByRole('button', { name: '保存个人合作方式', exact: true })).toBeDisabled()
  await expect(page.getByText(/摘要展示尚未允许匹配使用/)).toBeVisible()
  await use(page).check()
  await page.screenshot({
    path: 'test-results/personal-cooperation-filled-1440.png',
    fullPage: true,
    animations: 'disabled',
  })
  await page.setViewportSize({ width: 1280, height: 900 })
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  await page.screenshot({
    path: 'test-results/personal-cooperation-filled-1280.png',
    fullPage: true,
    animations: 'disabled',
  })
  await save(page)
  await page.reload()
  await expect(mode(page)).toHaveValue('BOTH_ACCEPTED')
  await expect(use(page)).toBeChecked()
  await expect(display(page)).toBeChecked()
  expect(await read(page)).toEqual({
    version: 2,
    mode: 'BOTH_ACCEPTED',
    useForMatching: true,
    displaySummary: true,
  })
  await use(page).uncheck()
  await expect(display(page)).toBeChecked()
  await expect(page.getByRole('button', { name: '保存个人合作方式', exact: true })).toBeDisabled()
  await display(page).uncheck()
  await save(page)
  await page.reload()
  await expect(mode(page)).toHaveValue('BOTH_ACCEPTED')
  await expect(use(page)).not.toBeChecked()
  await expect(display(page)).not.toBeChecked()
  expect(await read(page)).toEqual({
    version: 3,
    mode: 'BOTH_ACCEPTED',
    useForMatching: false,
    displaySummary: false,
  })
  expect(await Promise.all(urls.map((url) => read(page, url)))).toEqual(before)
})
test('real conflict and lost receipt require reread, malformed real response hides private editor', async ({
  page,
  context,
}) => {
  test.setTimeout(120000)
  await freshMinute()
  await account(page)
  const other = await context.newPage()
  await other.goto(path)
  await expect(mode(other)).toHaveValue('UNKNOWN')
  await mode(other).selectOption('ONLINE_ONLY')
  await save(other)
  await mode(page).selectOption('OFFLINE_ONLY')
  await save(page, 409)
  await expect(mode(page)).toHaveValue('OFFLINE_ONLY')
  await expect(page.getByText(/本页选择已保留，尚未保存/)).toBeVisible()
  await reloadChoice(page)
  await expect(mode(page)).toHaveValue('ONLINE_ONLY')
  let writes = 0
  page.on('request', (r) => {
    if (new URL(r.url()).pathname === endpoint && r.method() === 'PUT') writes++
  })
  // The PUT really commits. Only its browser response is deliberately discarded.
  await page.route(
    '**' + endpoint,
    async (route) => {
      const actual = await route.fetch()
      expect(actual.status()).toBe(200)
      await route.abort('failed')
    },
    { times: 1 },
  )
  await mode(page).selectOption('BOTH_ACCEPTED')
  await confirm(page).check()
  await page.getByRole('button', { name: '保存个人合作方式', exact: true }).click()
  await expect(page.getByText(/保存结果尚未确认/)).toBeVisible()
  expect(writes).toBe(1)
  await expect(mode(page)).toBeDisabled()
  expect(await read(page)).toEqual({
    version: 2,
    mode: 'BOTH_ACCEPTED',
    useForMatching: false,
    displaySummary: false,
  })
  await page.screenshot({
    path: 'test-results/personal-cooperation-uncertain.png',
    fullPage: true,
    animations: 'disabled',
  })
  await reloadChoice(page)
  await expect(mode(page)).toHaveValue('BOTH_ACCEPTED')
  await expect(page.getByText(/重新读取不等于已取得上次保存回执/)).toBeVisible()
  expect(writes).toBe(1)
  // Explicit adversarial mutation of a real GET, not a substitute service or a real privacy leak.
  await page.route('**' + endpoint, async (route) => {
    const actual = await route.fetch()
    expect(actual.status()).toBe(200)
    const payload = await actual.json()
    payload.data.privateEmail = 'must-not-render@example.invalid'
    await route.fulfill({ response: actual, json: payload })
  })
  await page.reload()
  await expect(page.locator('.personal-cooperation-form')).toHaveCount(0)
  await expect(page.getByText(/响应无法完整核对/)).toBeVisible()
  await expect(page.getByText('must-not-render@example.invalid', { exact: false })).toHaveCount(0)
  await page.unroute('**' + endpoint)
  await page.getByRole('button', { name: '重新加载', exact: true }).click()
  await expect(mode(page)).toHaveValue('BOTH_ACCEPTED')
  await other.close()
})
test('guest personal choice page never requests private preference', async ({ page }) => {
  let reads = 0
  page.on('request', (r) => {
    if (new URL(r.url()).pathname === endpoint) reads++
  })
  await page.goto(path)
  await expect(page.getByText('登录后继续', { exact: true })).toBeVisible()
  await expect(mode(page)).toHaveCount(0)
  expect(reads).toBe(0)
})
