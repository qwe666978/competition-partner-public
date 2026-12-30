import { randomUUID } from 'node:crypto'
import { expect, test, type Page } from '@playwright/test'
import { openAccountSetting } from './helpers/account-navigation'
test.use({ trace: 'off' })
const path = '/account/personal-location',
  endpoint = '/api/v1/me/location-preference'
const mode = (p: Page) => p.locator('#personal-location-mode')
const use = (p: Page) => p.locator('#personal-location-use')
const display = (p: Page) => p.locator('#personal-location-display')
const confirm = (p: Page) => p.locator('#personal-location-confirm')
async function read(p: Page, url = '/me/location-preference') {
  const response = await p.request.get('/api/v1' + url)
  expect(response.status(), await response.text()).toBe(200)
  return (await response.json()).data
}
async function account(p: Page) {
  const email = 'personal-location-ui-' + randomUUID() + '@example.invalid',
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
  await openAccountSetting(p, '合作资料', '个人接受城市')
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
  await p.getByRole('button', { name: '保存个人接受城市', exact: true }).click()
  const response = await pending
  expect(response.status(), await response.text()).toBe(expected)
  return response
}
async function reloadChoice(p: Page) {
  await p.getByRole('button', { name: '读取服务器状态', exact: true }).click()
  await p.getByRole('button', { name: '确认放弃并重新读取', exact: true }).click()
}
test('real personal city grants and uncertain revocation are verified by rereading', async ({
  page,
}) => {
  test.setTimeout(150000)
  await freshMinute()
  await account(page)
  expect(await read(page)).toEqual({
    version: 0,
    mode: 'UNKNOWN',
    cities: [],
    unavailableCityIds: [],
    useForMatching: false,
    displaySummary: false,
  })
  await mode(page).selectOption('SELECTED_CITIES')
  await page.getByRole('button', { name: '查询城市', exact: true }).click()
  await expect(page.getByText(/第 1 页，共/)).toBeVisible()
  for (const width of [1440, 1280]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(
      await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth),
    ).toBe(true)
    await page.screenshot({
      path: 'output/playwright/personal-location-' + width + '.png',
      fullPage: true,
    })
  }
  await mode(page).selectOption('ANY_CITY')
  const saved = await save(page)
  expect(saved.request().postDataJSON()).toEqual({
    expectedVersion: 0,
    mode: 'ANY_CITY',
    cityIds: [],
    useForMatching: false,
    displaySummary: false,
  })
  await use(page).check()
  await display(page).check()
  await save(page)
  expect((await read(page)).displaySummary).toBe(true)
  await use(page).uncheck()
  await display(page).uncheck()
  await page.route(
    '**' + endpoint,
    async (route) => {
      if (route.request().method() !== 'PUT') {
        await route.continue()
        return
      }
      const actual = await route.fetch()
      expect(actual.status()).toBe(200)
      await route.abort('failed')
    },
    { times: 1 },
  )
  await confirm(page).check()
  await page.getByRole('button', { name: '保存个人接受城市', exact: true }).click()
  await expect(page.getByText(/保存结果尚未确认/)).toBeVisible()
  expect((await read(page)).useForMatching).toBe(false)
  await reloadChoice(page)
  await expect(use(page)).not.toBeChecked()
  await expect(display(page)).not.toBeChecked()
  await expect(mode(page)).toHaveValue('ANY_CITY')
  await page.route('**' + endpoint, async (route) => {
    const actual = await route.fetch()
    const payload = await actual.json()
    payload.data.privateEvidence = 'must-not-display'
    await route.fulfill({ response: actual, json: payload })
  })
  await page.getByRole('button', { name: '读取服务器状态', exact: true }).click()
  await expect(page.getByText(/个人城市响应无法完整核对/).first()).toBeVisible()
  await expect(mode(page)).toHaveCount(0)
  await expect(page.getByText('must-not-display')).toHaveCount(0)
  await page.unroute('**' + endpoint)
  await page.getByRole('button', { name: '读取服务器状态', exact: true }).click()
  await expect(mode(page)).toHaveValue('ANY_CITY')
})
test('guest cannot request private location preference', async ({ page }) => {
  let reads = 0
  page.on('request', (r) => {
    if (r.url().includes(endpoint)) reads++
  })
  await page.goto(path)
  await expect(page.getByText('登录后继续', { exact: true })).toBeVisible()
  expect(reads).toBe(0)
})
