import { expect, test, type Page } from '@playwright/test'
import { openAccountSetting } from './helpers/account-navigation'

const path = '/account/matching-consent'
const saveName = '保存匹配授权'
const reloadName = '读取服务器版本（放弃本页修改）'
const useSkill = (page: Page) => page.getByLabel('允许技能用于匹配', { exact: true })
const displaySkill = (page: Page) => page.getByLabel('允许展示技能摘要', { exact: true })

async function createAccount(page: Page) {
  const email = `consent-ui-${Date.now()}-${Math.random().toString(36).slice(2, 7)}@example.test`
  await page.goto('/register')
  await page.getByLabel('昵称', { exact: false }).fill('授权页面测试账号')
  await page.getByLabel('邮箱', { exact: false }).fill(email)
  await page.getByLabel('密码', { exact: false }).fill('Consent-ui-test-123456')
  await page.getByText('我已满 18 岁，了解当前仅为本地测试版本', { exact: true }).click()
  await page.getByRole('button', { name: '创建账号', exact: true }).click()
  await expect(page).toHaveURL(/\/login\?registered=1/)
  await page.getByLabel('邮箱', { exact: false }).fill(email)
  await page.getByLabel('密码', { exact: false }).fill('Consent-ui-test-123456')
  await page.getByRole('button', { name: '登录', exact: true }).click()
  await expect(page).toHaveURL(/\/account$/)
  await openAccountSetting(page, '合作资料', '匹配字段授权')
  await expect(useSkill(page)).toBeVisible()
}
async function read(page: Page, endpoint: string) {
  const response = await page.request.get(`/api/v1${endpoint}`)
  expect(response.status()).toBe(200)
  return (await response.json()).data
}

test('真实服务：默认关闭、独立授权持久化、全部撤回且不改变原资料或其他开关', async ({ page }) => {
  await createAccount(page)
  const original = await Promise.all(
    ['/me', '/me/matching-profile', '/me/invitation-settings'].map((url) => read(page, url)),
  )
  expect(await read(page, '/me/matching-consent')).toEqual({
    version: 0,
    useFields: [],
    displayFields: [],
  })
  await expect(page.locator('.consent-form input:checked')).toHaveCount(0)
  await page.screenshot({ path: 'test-results/matching-consent-empty-desktop.png', fullPage: true })
  await displaySkill(page).check()
  await expect(page.getByRole('alert')).toContainText('尚未允许匹配使用')
  await expect(page.getByRole('button', { name: saveName, exact: true })).toBeDisabled()
  await expect(useSkill(page)).not.toBeChecked()
  for (const field of ['技能', '共同时间', '合作目标', '合作偏好']) {
    await page.getByLabel(`允许${field}用于匹配`, { exact: true }).check()
    await page.getByLabel(`允许展示${field}摘要`, { exact: true }).check()
  }
  await page.getByRole('button', { name: saveName, exact: true }).click()
  await expect(page.getByRole('status')).toContainText('匹配字段授权已保存')
  await page.reload()
  await expect(page.locator('.consent-form input:checked')).toHaveCount(8)
  const stored = await read(page, '/me/matching-consent')
  expect(stored.version).toBe(1)
  expect(stored.useFields).toEqual(['SKILLS', 'COMMON_TIME', 'GOALS', 'PREFERENCES'])
  expect(stored.displayFields).toEqual(stored.useFields)
  expect(
    await Promise.all(
      ['/me', '/me/matching-profile', '/me/invitation-settings'].map((url) => read(page, url)),
    ),
  ).toEqual(original)
  await page.screenshot({
    path: 'test-results/matching-consent-selected-desktop.png',
    fullPage: true,
  })
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  for (const checkbox of await page.locator('.consent-form input[type=checkbox]').all())
    await checkbox.uncheck()
  await page.getByRole('button', { name: saveName, exact: true }).click()
  await expect(page.getByRole('status')).toContainText('匹配字段授权已保存')
  await page.reload()
  await expect(page.locator('.consent-form input:checked')).toHaveCount(0)
  expect(await read(page, '/me/matching-consent')).toEqual({
    version: 2,
    useFields: [],
    displayFields: [],
  })
})

test('真实服务：两个页面的版本冲突保留选择，显式重读后采用最新授权', async ({ page, context }) => {
  await createAccount(page)
  const other = await context.newPage()
  await other.goto(path)
  await useSkill(other).check()
  await other.getByRole('button', { name: saveName, exact: true }).click()
  await expect(other.getByRole('status')).toContainText('匹配字段授权已保存')
  await page.getByLabel('允许合作目标用于匹配', { exact: true }).check()
  await page.getByRole('button', { name: saveName, exact: true }).click()
  await expect(page.getByRole('status')).toContainText('本页选择已保留')
  await expect(page.getByLabel('允许合作目标用于匹配', { exact: true })).toBeChecked()
  await expect(useSkill(page)).not.toBeChecked()
  await expect(page.getByRole('button', { name: saveName, exact: true })).toBeDisabled()
  await page.screenshot({
    path: 'test-results/matching-consent-conflict-desktop.png',
    fullPage: true,
  })
  await page.getByRole('button', { name: reloadName, exact: true }).click()
  await expect(useSkill(page)).toBeChecked()
  await expect(page.getByLabel('允许合作目标用于匹配', { exact: true })).not.toBeChecked()
  expect(await read(page, '/me/matching-consent')).toEqual({
    version: 1,
    useFields: ['SKILLS'],
    displayFields: [],
  })
  await other.close()
})

test('真实服务：其他窗口退出后保存遭拒，不重试、不显示成功', async ({ page }) => {
  await createAccount(page)
  const csrf = await read(page, '/auth/csrf')
  const logout = await page.request.post('/api/v1/auth/logout', {
    headers: { [csrf.headerName]: csrf.token },
  })
  expect(logout.status()).toBe(204)
  let writes = 0
  page.on('request', (request) => {
    if (request.url().endsWith('/me/matching-consent') && request.method() === 'PUT') writes++
  })
  await useSkill(page).check()
  await page.getByRole('button', { name: saveName, exact: true }).click()
  await expect(page.getByRole('status')).toContainText('页面不会自动重试保存')
  await expect(page.getByRole('button', { name: saveName, exact: true })).toBeDisabled()
  expect(writes).toBe(1)
  await page.getByRole('button', { name: reloadName, exact: true }).click()
  await expect(page.getByRole('link', { name: '登录已失效，重新登录', exact: true })).toBeVisible()
})

test('真实服务：游客直接访问不显示授权编辑器', async ({ page }) => {
  await page.goto(path)
  await expect(page.getByRole('heading', { name: '登录后管理匹配授权' })).toBeVisible()
  await expect(page.locator('.consent-form')).toHaveCount(0)
  await page.screenshot({ path: 'test-results/matching-consent-login-desktop.png', fullPage: true })
})

test('合成界面：读取失败可恢复，年龄拒绝及限流后仍禁止重复保存', async ({ page }) => {
  // This scenario checks rendered error states, not actual server age/rate enforcement.
  await page.route('**/api/v1/me', (route) =>
    route.fulfill({
      json: {
        data: {
          id: 'synthetic-consent-ui',
          nickname: '合成界面测试',
          email: 'synthetic@example.test',
          roles: ['USER'],
          school: null,
          major: null,
          cityCode: null,
          bio: null,
          background: null,
          visibility: 'PRIVATE',
          discoverable: false,
          version: 0,
          emailVerified: false,
        },
      },
    }),
  )
  let failRead = true
  let writeStatus = 403
  let writes = 0
  await page.route('**/api/v1/me/matching-consent', (route) => {
    if (route.request().method() === 'GET')
      return route.fulfill(
        failRead
          ? { status: 503, json: { code: 'TEST', message: '测试读取失败' } }
          : { json: { data: { version: 0, useFields: [], displayFields: [] } } },
      )
    writes++
    return route.fulfill({
      status: writeStatus,
      json: {
        code: 'TEST',
        message: writeStatus === 403 ? '测试年龄权限不足' : '测试操作过于频繁，请稍后重试',
      },
    })
  })
  await page.goto(path)
  await expect(page.getByRole('status')).toContainText('测试读取失败')
  await page.screenshot({
    path: 'test-results/matching-consent-read-error-desktop.png',
    fullPage: true,
  })
  failRead = false
  await page.getByRole('button', { name: '重新加载', exact: true }).click()
  await useSkill(page).check()
  await page.getByRole('button', { name: saveName, exact: true }).click()
  await expect(page.getByRole('status')).toContainText('测试年龄权限不足')
  await expect(page.getByRole('button', { name: saveName, exact: true })).toBeDisabled()
  expect(writes).toBe(1)
  await page.getByRole('button', { name: reloadName, exact: true }).click()
  await expect(useSkill(page)).not.toBeChecked()
  writeStatus = 429
  await page.getByRole('button', { name: saveName, exact: true }).click()
  await expect(page.getByRole('status')).toContainText('测试操作过于频繁')
  await expect(page.getByRole('button', { name: saveName, exact: true })).toBeDisabled()
  expect(writes).toBe(2)
  await page.screenshot({
    path: 'test-results/matching-consent-limited-desktop.png',
    fullPage: true,
  })
})
