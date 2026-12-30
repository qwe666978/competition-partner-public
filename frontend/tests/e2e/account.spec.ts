import { expect, test } from '@playwright/test'

test('real account lifecycle: register, login, save, reload and logout', async ({ page }) => {
  const email = `browser-${Date.now()}@example.test`
  await page.goto('/register')
  await page.screenshot({ path: 'test-results/register-desktop.png', fullPage: true })
  await page.getByLabel('昵称', { exact: false }).fill('浏览器测试者')
  await page.getByLabel('邮箱', { exact: false }).fill(email)
  await page.getByLabel('密码', { exact: false }).fill('Browser-test-123456')
  await page.getByText('我已满 18 岁，了解当前仅为本地测试版本', { exact: true }).click()
  await expect(page.getByRole('checkbox')).toBeChecked()
  await page.getByRole('button', { name: '创建账号', exact: true }).click()
  await expect(page).toHaveURL(/\/login\?registered=1/)
  await page.getByLabel('邮箱', { exact: false }).fill(email)
  await page.getByLabel('密码', { exact: false }).fill('Browser-test-123456')
  await page.getByRole('button', { name: '登录', exact: true }).click()
  await expect(page).toHaveURL(/\/account$/)
  await page.getByLabel('昵称', { exact: false }).fill('已保存的测试者')
  await page.getByLabel('个人介绍', { exact: false }).fill('自动化测试数据，不是真实用户履历。')
  await page.getByRole('button', { name: '保存资料', exact: true }).click()
  await expect(page.getByRole('status').filter({ hasText: '资料已保存' })).toBeVisible()
  await page.screenshot({ path: 'test-results/profile-desktop.png', fullPage: true })
  await page.reload()
  await expect(page.getByLabel('昵称', { exact: false })).toHaveValue('已保存的测试者')
  await page.getByRole('button', { name: '退出', exact: true }).click()
  await expect(page).toHaveURL(/\/login$/)
  await page.goto('/account')
  await expect(page.getByRole('heading', { name: '登录后管理你的资料' })).toBeVisible()
})

test('real invalid login shows an error and leaves the account unauthenticated', async ({
  page,
}) => {
  const email = `missing-browser-${Date.now()}@example.test`
  await page.goto('/login')
  await page.getByLabel('邮箱', { exact: false }).fill(email)
  await page.getByLabel('密码', { exact: false }).fill('Wrong-test-password-123')
  const loginButton = page.getByRole('button', { name: '登录', exact: true })
  await loginButton.click()
  await expect(page.getByRole('status')).toBeVisible()
  await expect(page.getByRole('status')).toContainText('邮箱或密码不正确')
  await expect(loginButton).toBeEnabled()
  await expect(page.getByLabel('邮箱', { exact: false })).toHaveValue(email)
  await expect(page).toHaveURL(/\/login$/)
  // Do not capture the filled password, even though this is an isolated test credential.
  await page.getByLabel('密码', { exact: false }).fill('')
  await page.screenshot({ path: 'test-results/login-error-desktop.png', fullPage: true })
  await page.goto('/account')
  await expect(page.getByRole('heading', { name: '登录后管理你的资料' })).toBeVisible()
})

test('desktop pages fit 1440px without horizontal overflow', async ({ page }) => {
  for (const route of [
    '/',
    '/register',
    '/login',
    '/account',
    '/account/matching-profile',
    '/account/security',
    '/missing-page',
  ]) {
    await page.goto(route)
    await expect(page.locator('h1, h2').first()).toBeVisible()
    const overflow = await page.evaluate(
      () => document.documentElement.scrollWidth > window.innerWidth,
    )
    expect(overflow, route).toBe(false)
  }
  await page.goto('/')
  await page.screenshot({ path: 'test-results/home-desktop.png', fullPage: true })
})
