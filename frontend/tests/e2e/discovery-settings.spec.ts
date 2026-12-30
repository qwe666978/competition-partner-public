import { expect, test, type Page } from '@playwright/test'
import { openAccountSetting } from './helpers/account-navigation'

const path = '/account/discovery-settings'
const saveName = '保存被发现设置'
const reloadName = '读取服务器版本（放弃本页修改）'
const choice = (page: Page) => page.getByLabel('允许在队长推荐中被发现', { exact: true })
const confirm = (page: Page) => page.getByLabel('确认保存本次被发现设置', { exact: true })
async function read(page: Page, endpoint: string) {
  const response = await page.request.get(`/api/v1${endpoint}`)
  expect(response.status()).toBe(200)
  return (await response.json()).data
}
async function createAccount(page: Page) {
  const email = `discovery-ui-${Date.now()}-${Math.random().toString(36).slice(2, 7)}@example.test`
  await page.goto('/register')
  await page.getByLabel('昵称', { exact: false }).fill('被发现页面测试账号')
  await page.getByLabel('邮箱', { exact: false }).fill(email)
  await page.getByLabel('密码', { exact: false }).fill('Discovery-ui-test-123456')
  await page.getByText('我已满 18 岁，了解当前仅为本地测试版本', { exact: true }).click()
  await page.getByRole('button', { name: '创建账号', exact: true }).click()
  await expect(page).toHaveURL(/\/login\?registered=1/)
  await page.getByLabel('邮箱', { exact: false }).fill(email)
  await page.getByLabel('密码', { exact: false }).fill('Discovery-ui-test-123456')
  await page.getByRole('button', { name: '登录', exact: true }).click()
  await expect(page).toHaveURL(/\/account$/)
  await openAccountSetting(page, '个人设置', '被发现设置')
  await expect(choice(page)).toBeVisible()
}
async function select(page: Page, enabled: boolean) {
  await choice(page).setChecked(enabled)
  await confirm(page).check()
}

test('真实服务：默认关闭、确认后启闭持久化，不改变其他隐私设置，两个桌面宽度无横向溢出', async ({
  page,
}) => {
  await createAccount(page)
  const original = await Promise.all(
    ['/me', '/me/invitation-settings', '/me/matching-consent', '/me/matching-profile'].map((url) =>
      read(page, url),
    ),
  )
  await expect(
    page.getByRole('heading', { name: '已保存状态：不允许被发现', exact: true }),
  ).toBeVisible()
  expect(await read(page, '/me/discovery-settings')).toEqual({ enabled: false, version: 0 })
  await page.screenshot({ path: 'test-results/discovery-settings-off-desktop.png', fullPage: true })
  await choice(page).check()
  await expect(page.getByRole('button', { name: saveName, exact: true })).toBeDisabled()
  await expect(
    page.getByRole('heading', { name: '已保存状态：不允许被发现', exact: true }),
  ).toBeVisible()
  expect(await read(page, '/me/discovery-settings')).toEqual({ enabled: false, version: 0 })
  await confirm(page).check()
  await page.getByRole('button', { name: saveName, exact: true }).click()
  await expect(page.getByRole('status')).toContainText('被发现设置已保存')
  await page.reload()
  await expect(choice(page)).toBeChecked()
  await expect(confirm(page)).not.toBeChecked()
  await expect(
    page.getByRole('heading', { name: '已保存状态：允许被发现', exact: true }),
  ).toBeVisible()
  expect(await read(page, '/me/discovery-settings')).toEqual({ enabled: true, version: 1 })
  const after = await Promise.all(
    ['/me', '/me/invitation-settings', '/me/matching-consent', '/me/matching-profile'].map((url) =>
      read(page, url),
    ),
  )
  expect(after).toEqual([{ ...original[0], discoverable: true }, ...original.slice(1)])
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  await page.screenshot({ path: 'test-results/discovery-settings-on-desktop.png', fullPage: true })
  await page.setViewportSize({ width: 1280, height: 800 })
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  await page.screenshot({
    path: 'test-results/discovery-settings-on-1280-desktop.png',
    fullPage: true,
  })
  await select(page, false)
  await page.getByRole('button', { name: saveName, exact: true }).click()
  await expect(page.getByRole('status')).toContainText('被发现设置已保存')
  await page.reload()
  await expect(choice(page)).not.toBeChecked()
  expect(await read(page, '/me/discovery-settings')).toEqual({ enabled: false, version: 2 })
  expect(
    await Promise.all(
      ['/me', '/me/invitation-settings', '/me/matching-consent', '/me/matching-profile'].map(
        (url) => read(page, url),
      ),
    ),
  ).toEqual(original)
})

test('真实服务：两页面冲突保留草稿、手动读取最新状态、不自动再次保存', async ({
  page,
  context,
}) => {
  await createAccount(page)
  const other = await context.newPage()
  await other.goto(path)
  await select(other, true)
  await other.getByRole('button', { name: saveName, exact: true }).click()
  await expect(other.getByRole('status')).toContainText('被发现设置已保存')
  await select(page, true)
  await page.getByRole('button', { name: saveName, exact: true }).click()
  await expect(page.getByRole('status')).toContainText('本页选择已保留')
  await expect(choice(page)).toBeChecked()
  await expect(confirm(page)).not.toBeChecked()
  await expect(
    page.getByRole('heading', { name: '已保存状态：不允许被发现', exact: true }),
  ).toBeVisible()
  await expect(page.getByRole('button', { name: saveName, exact: true })).toBeDisabled()
  await page.screenshot({
    path: 'test-results/discovery-settings-conflict-desktop.png',
    fullPage: true,
  })
  await page.getByRole('button', { name: reloadName, exact: true }).click()
  await expect(
    page.getByRole('heading', { name: '已保存状态：允许被发现', exact: true }),
  ).toBeVisible()
  await expect(page.getByRole('button', { name: saveName, exact: true })).toBeDisabled()
  expect(await read(page, '/me/discovery-settings')).toEqual({ enabled: true, version: 1 })
  await other.close()
})

test('真实服务：其他窗口退出后拒绝保存，重新读取提示登录', async ({ page }) => {
  await createAccount(page)
  const csrf = await read(page, '/auth/csrf')
  expect(
    (
      await page.request.post('/api/v1/auth/logout', { headers: { [csrf.headerName]: csrf.token } })
    ).status(),
  ).toBe(204)
  let writes = 0
  page.on('request', (request) => {
    if (request.url().endsWith('/me/discovery-settings') && request.method() === 'PUT') writes++
  })
  await select(page, true)
  await page.getByRole('button', { name: saveName, exact: true }).click()
  await expect(page.getByRole('status')).toContainText('页面不会自动重试保存')
  await expect(page.getByRole('button', { name: saveName, exact: true })).toBeDisabled()
  expect(writes).toBe(1)
  await page.getByRole('button', { name: reloadName, exact: true }).click()
  await expect(page.getByRole('link', { name: '登录已失效，重新登录', exact: true })).toBeVisible()
})

test('真实服务：游客直接访问没有编辑器，也不请求授权设置', async ({ page }) => {
  let reads = 0
  page.on('request', (request) => {
    if (request.url().endsWith('/me/discovery-settings')) reads++
  })
  await page.goto(path)
  await expect(page.getByRole('heading', { name: '登录后管理被发现设置' })).toBeVisible()
  await expect(page.locator('.discovery-settings-form')).toHaveCount(0)
  expect(reads).toBe(0)
  await page.screenshot({
    path: 'test-results/discovery-settings-login-desktop.png',
    fullPage: true,
  })
})

test('合成界面：读取中、失败恢复、年龄拒绝及限流均不误报已保存', async ({ page }) => {
  // Render-only error checks; they do not prove server age/rate enforcement.
  await page.route('**/api/v1/me', (route) =>
    route.fulfill({
      json: {
        data: {
          id: 'synthetic-discovery-ui',
          nickname: '合成发现界面测试',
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
  let release!: () => void
  const gate = new Promise<void>((done) => {
    release = done
  })
  let failRead = true
  let writeStatus = 403
  let writes = 0
  await page.route('**/api/v1/me/discovery-settings', async (route) => {
    if (route.request().method() === 'GET') {
      await gate
      return route.fulfill(
        failRead
          ? { status: 503, json: { code: 'TEST', message: '测试读取失败' } }
          : { json: { data: { enabled: false, version: 0 } } },
      )
    }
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
  await expect(page.getByLabel('正在读取被发现设置')).toBeVisible()
  await page.screenshot({
    path: 'test-results/discovery-settings-loading-desktop.png',
    fullPage: true,
  })
  release()
  await expect(page.getByRole('status')).toContainText('测试读取失败')
  await page.screenshot({
    path: 'test-results/discovery-settings-read-error-desktop.png',
    fullPage: true,
  })
  failRead = false
  await page.getByRole('button', { name: '重新加载', exact: true }).click()
  await select(page, true)
  await page.getByRole('button', { name: saveName, exact: true }).click()
  await expect(page.getByRole('status')).toContainText('测试年龄权限不足')
  await expect(page.getByRole('button', { name: saveName, exact: true })).toBeDisabled()
  expect(writes).toBe(1)
  await page.getByRole('button', { name: reloadName, exact: true }).click()
  await expect(choice(page)).not.toBeChecked()
  writeStatus = 429
  await select(page, true)
  await page.getByRole('button', { name: saveName, exact: true }).click()
  await expect(page.getByRole('status')).toContainText('测试操作过于频繁')
  await expect(page.getByRole('button', { name: saveName, exact: true })).toBeDisabled()
  expect(writes).toBe(2)
  await page.screenshot({
    path: 'test-results/discovery-settings-limited-desktop.png',
    fullPage: true,
  })
})
