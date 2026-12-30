import { randomUUID } from 'node:crypto'
import { expect, test, type Page } from '@playwright/test'

async function login(page: Page, email: string, password: string) {
  await page.goto('/login')
  await page.getByLabel('邮箱', { exact: false }).fill(email)
  await page.getByLabel('密码', { exact: false }).fill(password)
  await page.getByRole('button', { name: '登录', exact: true }).click()
  await expect(page).toHaveURL(/\/account$/)
}
async function account(page: Page) {
  const email = `security-browser-${randomUUID()}@example.test`
  const password = `Original-test-${randomUUID()}`
  await page.goto('/register')
  await page.getByLabel('昵称', { exact: false }).fill('账号安全测试者')
  await page.getByLabel('邮箱', { exact: false }).fill(email)
  await page.getByLabel('密码', { exact: false }).fill(password)
  await page.getByText('我已满 18 岁，了解当前仅为本地测试版本', { exact: true }).click()
  await page.getByRole('button', { name: '创建账号', exact: true }).click()
  await expect(page).toHaveURL(/\/login\?registered=1/)
  await login(page, email, password)
  return { email, password }
}
const isAction = (url: string, path: string) => new URL(url).pathname === `/api/v1${path}`

test('password change rejects wrong current password and revokes old sessions', async ({
  page,
  browser,
}) => {
  const { email, password } = await account(page)
  const newPassword = `Updated-test-${randomUUID()}`
  const otherContext = await browser.newContext({ viewport: { width: 1440, height: 1000 } })
  try {
    const other = await otherContext.newPage()
    await login(other, email, password)
    await page.goto('/account/security')
    await expect(page.getByText('最晚重新登录时间', { exact: true })).toBeVisible()
    await page.getByLabel('当前密码', { exact: true }).fill('Incorrect-test-passphrase')
    await page.getByLabel('新密码', { exact: true }).fill(newPassword)
    await page.getByLabel('确认新密码', { exact: true }).fill(newPassword)
    const rejected = page.waitForResponse((response) => isAction(response.url(), '/me/password'))
    await page.getByRole('button', { name: '修改密码并退出登录', exact: true }).click()
    expect((await rejected).status()).toBe(400)
    await expect(page.getByRole('status')).toBeVisible()
    expect((await otherContext.request.get('http://127.0.0.1:5173/api/v1/me')).status()).toBe(200)
    await page.getByLabel('当前密码', { exact: true }).fill(password)
    const changed = page.waitForResponse((response) => isAction(response.url(), '/me/password'))
    await page.getByRole('button', { name: '修改密码并退出登录', exact: true }).click()
    expect((await changed).status()).toBe(204)
    await expect(page).toHaveURL(/\/login\?passwordChanged=1/)
    await expect(page.getByRole('status')).toContainText('密码已修改')
    expect((await otherContext.request.get('http://127.0.0.1:5173/api/v1/me')).status()).toBe(401)
    await other.goto('/account')
    await expect(other.getByRole('heading', { name: '登录后管理你的资料' })).toBeVisible()
    await page.getByLabel('邮箱', { exact: false }).fill(email)
    await page.getByLabel('密码', { exact: false }).fill(password)
    const invalidOldPassword = page.waitForResponse((response) =>
      isAction(response.url(), '/auth/login'),
    )
    await page.getByRole('button', { name: '登录', exact: true }).click()
    expect((await invalidOldPassword).status()).toBe(401)
    await page.getByLabel('密码', { exact: false }).fill(newPassword)
    await page.getByRole('button', { name: '登录', exact: true }).click()
    await expect(page).toHaveURL(/\/account$/)
    await page.goto('/account/security')
    await expect(page.getByText('最晚重新登录时间', { exact: true })).toBeVisible()
    await expect(page.locator('input[type="password"]').first()).toHaveValue('')
    await page.screenshot({ path: 'test-results/security-desktop.png', fullPage: true })
    expect(
      await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth),
    ).toBe(false)
  } finally {
    await otherContext.close()
  }
})

test('revoking all sessions rejects another browser context but preserves saved data', async ({
  page,
  browser,
}) => {
  const { email, password } = await account(page)
  await page.getByLabel('个人介绍', { exact: false }).fill('账号安全自动化测试资料，不是真实履历。')
  await page.getByRole('button', { name: '保存资料', exact: true }).click()
  await expect(page.getByRole('status').filter({ hasText: '资料已保存' })).toBeVisible()
  const otherContext = await browser.newContext({ viewport: { width: 1440, height: 1000 } })
  try {
    const other = await otherContext.newPage()
    await login(other, email, password)
    await page.goto('/account/security')
    await page.getByLabel('验证当前密码', { exact: true }).fill(password)
    const revoked = page.waitForResponse((response) =>
      isAction(response.url(), '/me/sessions/revoke'),
    )
    await page.getByRole('button', { name: '退出所有登录', exact: true }).click()
    expect((await revoked).status()).toBe(204)
    await expect(page).toHaveURL(/\/login\?sessionsRevoked=1/)
    await expect(page.getByRole('status')).toContainText('已退出全部登录')
    expect(
      (await otherContext.request.get('http://127.0.0.1:5173/api/v1/me/matching-profile')).status(),
    ).toBe(401)
    await other.goto('/account/matching-profile')
    await expect(other.getByRole('heading', { name: '登录后填写合作资料' })).toBeVisible()
    await login(page, email, password)
    await expect(page.getByLabel('个人介绍', { exact: false })).toHaveValue(
      '账号安全自动化测试资料，不是真实履历。',
    )
  } finally {
    await otherContext.close()
  }
})
