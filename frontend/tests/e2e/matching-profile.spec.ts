import { expect, test, type Page } from '@playwright/test'
import { openAccountSetting } from './helpers/account-navigation'
import { freshMinute } from './helpers/experience-source'

// 前面的账号、草稿和授权用例共发起 9 次注册。给本组和后续重复注册、会话用例留出新窗口。
test.beforeAll(async () => {
  test.setTimeout(75_000)
  await freshMinute()
})

async function createAccount(page: Page) {
  const email = `matching-browser-${Date.now()}@example.test`
  await page.goto('/register')
  await page.getByLabel('昵称', { exact: false }).fill('合作资料测试者')
  await page.getByLabel('邮箱', { exact: false }).fill(email)
  await page.getByLabel('密码', { exact: false }).fill('Matching-test-123456')
  await page.getByText('我已满 18 岁，了解当前仅为本地测试版本', { exact: true }).click()
  await page.getByRole('button', { name: '创建账号', exact: true }).click()
  await expect(page).toHaveURL(/\/login\?registered=1/)
  await page.getByLabel('邮箱', { exact: false }).fill(email)
  await page.getByLabel('密码', { exact: false }).fill('Matching-test-123456')
  await page.getByRole('button', { name: '登录', exact: true }).click()
  await expect(page).toHaveURL(/\/account$/)
  await openAccountSetting(page, '合作资料', '技能、时间与偏好')
  await expect(page.getByLabel('时区', { exact: true })).toHaveValue('Asia/Shanghai')
}

test('real matching profile saves, reloads and clears skills, time and preferences', async ({
  page,
}) => {
  await createAccount(page)
  await expect(page.getByText('尚未填写技能', { exact: false })).toBeVisible()
  await page.screenshot({ path: 'test-results/matching-profile-empty-desktop.png', fullPage: true })
  await page.getByRole('button', { name: '添加技能', exact: true }).click()
  const skillId = await page.locator('#skill-0 option').nth(1).getAttribute('value')
  expect(skillId).toBeTruthy()
  await page.getByLabel('技能 1', { exact: true }).selectOption(skillId!)
  await page.getByLabel('熟练度 1', { exact: true }).selectOption({ index: 1 })
  await page.getByRole('button', { name: '添加时段', exact: true }).click()
  await page.getByLabel('开始时间 1', { exact: true }).fill('18:00')
  await page.getByLabel('结束时间 1', { exact: true }).fill('20:00')
  await page.getByLabel('合作方式', { exact: true }).selectOption({ index: 1 })
  await page.getByRole('group', { name: '合作目标' }).getByRole('checkbox').first().check()
  await page.getByRole('group', { name: '合作习惯' }).getByRole('checkbox').first().check()
  await page.getByRole('button', { name: '保存合作资料', exact: true }).click()
  await expect(page.getByRole('status')).toContainText('已保存')
  await page.reload()
  await expect(page.getByLabel('技能 1', { exact: true })).toHaveValue(skillId!)
  await expect(page.getByLabel('开始时间 1', { exact: true })).toHaveValue('18:00')
  await expect(
    page.getByRole('group', { name: '合作目标' }).getByRole('checkbox').first(),
  ).toBeChecked()
  await page.screenshot({ path: 'test-results/matching-profile-desktop.png', fullPage: true })
  expect(await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth)).toBe(
    false,
  )
  await page.getByRole('button', { name: '移除技能 1', exact: true }).click()
  await page.getByRole('button', { name: '移除时段 1', exact: true }).click()
  await page.getByLabel('合作方式', { exact: true }).selectOption({ index: 0 })
  await page.getByRole('group', { name: '合作目标' }).getByRole('checkbox').first().uncheck()
  await page.getByRole('group', { name: '合作习惯' }).getByRole('checkbox').first().uncheck()
  await page.getByRole('button', { name: '保存合作资料', exact: true }).click()
  await expect(page.getByRole('status')).toContainText('已保存')
  await page.reload()
  await expect(page.getByText('尚未填写技能', { exact: false })).toBeVisible()
  await expect(page.getByText('尚未填写时间', { exact: false })).toBeVisible()
  await expect(
    page.getByRole('group', { name: '合作目标' }).getByRole('checkbox').first(),
  ).not.toBeChecked()
})

test('real version conflict preserves input until an explicit server reload', async ({
  page,
  context,
}) => {
  await createAccount(page)
  const otherPage = await context.newPage()
  await otherPage.goto('/account/matching-profile')
  await otherPage.getByLabel('时区', { exact: true }).fill('UTC')
  await otherPage.getByRole('button', { name: '保存合作资料', exact: true }).click()
  await expect(otherPage.getByRole('status')).toContainText('已保存')
  await page.getByLabel('时区', { exact: true }).fill('Asia/Tokyo')
  await page.getByRole('button', { name: '保存合作资料', exact: true }).click()
  await expect(page.getByRole('status')).toContainText('本页输入已保留')
  await expect(page.getByLabel('时区', { exact: true })).toHaveValue('Asia/Tokyo')
  await expect(page.getByRole('button', { name: '保存合作资料', exact: true })).toBeDisabled()
  await page.screenshot({
    path: 'test-results/matching-profile-conflict-desktop.png',
    fullPage: true,
  })
  await page.getByRole('button', { name: '读取服务器版本（放弃本页修改）', exact: true }).click()
  await expect(page.getByLabel('时区', { exact: true })).toHaveValue('UTC')
  await expect(page.getByRole('button', { name: '保存合作资料', exact: true })).toBeEnabled()
  await otherPage.close()
})
