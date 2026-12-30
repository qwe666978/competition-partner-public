import { randomUUID } from 'node:crypto'
import { expect, test, type Page, type Response } from '@playwright/test'

async function fillRegistration(page: Page, email: string, password: string, nickname: string) {
  await page.getByLabel('昵称', { exact: false }).fill(nickname)
  await page.getByLabel('邮箱', { exact: false }).fill(email)
  await page.getByLabel('密码', { exact: false }).fill(password)
  await page.getByText('我已满 18 岁，了解当前仅为本地测试版本', { exact: true }).click()
  await expect(page.getByRole('checkbox')).toBeChecked()
}

const isRegistrationResponse = (response: Response) =>
  new URL(response.url()).pathname === '/api/v1/auth/register' &&
  response.request().method() === 'POST'

test('duplicate registration is rejected and the original account can still log in', async ({
  page,
}) => {
  const email = `duplicate-browser-${randomUUID()}@example.test`
  const originalPassword = `Browser-test-${randomUUID()}`
  const originalNickname = '重复注册测试者'
  await page.goto('/register')
  await fillRegistration(page, email, originalPassword, originalNickname)
  const created = page.waitForResponse(isRegistrationResponse)
  await page.getByRole('button', { name: '创建账号', exact: true }).click()
  expect((await created).status()).toBe(201)
  await expect(page).toHaveURL(/\/login\?registered=1/)

  await page.goto('/register')
  await fillRegistration(page, email, `Duplicate-attempt-${randomUUID()}`, '不应覆盖原昵称')
  const duplicate = page.waitForResponse(isRegistrationResponse)
  const registerButton = page.getByRole('button', { name: '创建账号', exact: true })
  await registerButton.click()
  const rejected = await duplicate
  expect(rejected.status()).toBe(409)
  expect((await rejected.json()).code).toBe('REGISTRATION_UNAVAILABLE')
  await expect(page.getByRole('status')).toContainText('无法使用这些信息注册')
  await expect(page).toHaveURL(/\/register$/)
  await expect(registerButton).toBeEnabled()
  await expect(page.getByLabel('邮箱', { exact: false })).toHaveValue(email)
  // Keep credentials out of the evidence image, even though this account is only test data.
  await page.getByLabel('密码', { exact: false }).fill('')
  const evidencePath = 'test-results/registration-duplicate-desktop.png'
  await page.screenshot({ path: evidencePath, fullPage: true })
  await test.info().attach('重复注册提示（密码已清空）', {
    path: evidencePath,
    contentType: 'image/png',
  })

  await page.getByRole('link', { name: '去登录', exact: true }).click()
  await page.getByLabel('邮箱', { exact: false }).fill(email)
  await page.getByLabel('密码', { exact: false }).fill(originalPassword)
  await page.getByRole('button', { name: '登录', exact: true }).click()
  await expect(page).toHaveURL(/\/account$/)
  await expect(page.getByLabel('昵称', { exact: false })).toHaveValue(originalNickname)
})
