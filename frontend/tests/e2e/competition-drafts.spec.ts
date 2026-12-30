import { randomUUID } from 'node:crypto'
import { expect, test, type Page } from '@playwright/test'

const isDraftAction = (url: string) =>
  new URL(url).pathname.startsWith('/api/v1/me/competition-drafts')
async function account(page: Page) {
  const email = `draft-browser-${randomUUID()}@example.test`
  const password = `Draft-test-${randomUUID()}`
  await page.goto('/register')
  await page.getByLabel('昵称', { exact: false }).fill('赛事草稿自动化测试者')
  await page.getByLabel('邮箱', { exact: false }).fill(email)
  await page.getByLabel('密码', { exact: false }).fill(password)
  await page.getByText('我已满 18 岁，了解当前仅为本地测试版本', { exact: true }).click()
  await page.getByRole('button', { name: '创建账号', exact: true }).click()
  await expect(page).toHaveURL(/\/login\?registered=1/)
  await page.getByLabel('邮箱', { exact: false }).fill(email)
  await page.getByLabel('密码', { exact: false }).fill(password)
  await page.getByRole('button', { name: '登录', exact: true }).click()
  await expect(page).toHaveURL(/\/account$/)
}
async function create(page: Page, title: string) {
  await page.goto('/account/competition-drafts/new')
  await page.getByLabel('赛事系列名称', { exact: false }).fill(`自动化测试系列-${randomUUID()}`)
  await page.getByLabel('主办方名称', { exact: false }).fill('自动化测试填写，非真实主办方')
  await page.getByLabel('届次代码', { exact: false }).fill('2026')
  await page.getByLabel('届次名称', { exact: false }).fill('2026测试届')
  await page.getByLabel('草稿标题', { exact: false }).fill(title)
  await page.getByLabel('竞赛分类', { exact: false }).selectOption('TECHNOLOGY')
  await page.getByLabel('官方公告链接', { exact: true }).fill('https://example.com/test-notice')
  await page
    .getByLabel('官方报名链接', { exact: true })
    .fill('https://register.example.com/test-entry')
  const created = page.waitForResponse(
    (response) => response.request().method() === 'POST' && isDraftAction(response.url()),
  )
  await page.getByRole('button', { name: '创建并保存草稿', exact: true }).click()
  const response = await created
  expect(response.status()).toBe(201)
  expect((await response.json()).data).toMatchObject({
    reviewStatus: 'DRAFT',
    publicationStatus: 'UNPUBLISHED',
    sourceVerifiedAt: null,
  })
  await expect(page).toHaveURL(/\/account\/competition-drafts\/\d+$/)
  await expect(page.getByLabel('草稿标题', { exact: false })).toHaveValue(title)
  return new URL(page.url()).pathname
}

test('private competition draft can be created, saved, reloaded and listed without official claims', async ({
  page,
}) => {
  await page.goto('/account/competition-drafts')
  await expect(page.getByRole('heading', { name: '登录后管理赛事草稿' })).toBeVisible()
  await account(page)
  await page.goto('/account/competition-drafts')
  await expect(page.getByRole('heading', { name: '还没有赛事草稿' })).toBeVisible()
  const title = '自动化测试赛事草稿，不是真实赛事'
  const path = await create(page, title)
  await expect(page.getByLabel('赛事系列名称', { exact: false })).toBeDisabled()
  await expect(page.getByText('已保存公告域名：example.com', { exact: true })).toBeVisible()
  await expect(page.locator('a[href="https://example.com/test-notice"]')).toHaveCount(0)
  await page
    .getByLabel('赛事简介', { exact: true })
    .fill('这是自动化测试草稿，不是真实赛事、奖项或官方认证。')
  await page.getByLabel('参赛方式', { exact: false }).selectOption('INDIVIDUAL')
  const saved = page.waitForResponse(
    (response) => response.request().method() === 'PUT' && isDraftAction(response.url()),
  )
  await page.getByRole('button', { name: '保存草稿', exact: true }).click()
  expect((await saved).status()).toBe(200)
  await expect(page.getByRole('status').filter({ hasText: '草稿已保存' })).toBeVisible()
  await page.reload()
  await expect(page.getByLabel('赛事简介', { exact: true })).toHaveValue(
    '这是自动化测试草稿，不是真实赛事、奖项或官方认证。',
  )
  await expect(page.getByLabel('最少人数', { exact: true })).toHaveValue('1')
  await expect(page.getByLabel('最多人数', { exact: true })).toHaveValue('1')
  await expect(page.getByText('当前修订：草稿 · 赛事整体：未公开', { exact: true })).toBeVisible()
  expect(await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth)).toBe(
    false,
  )
  await page.screenshot({ path: 'test-results/competition-draft-desktop.png', fullPage: true })
  await page.goto('/account/competition-drafts')
  await expect(page.getByText(title, { exact: true })).toBeVisible()
  await page.getByRole('link', { name: '查看与编辑', exact: true }).click()
  await expect(page).toHaveURL(new RegExp(`${path}$`))
})

test('a real draft version conflict preserves input until explicit server reload', async ({
  page,
  context,
}) => {
  await account(page)
  const path = await create(page, '版本冲突自动化测试草稿，非真实赛事')
  const other = await context.newPage()
  await other.goto(path)
  await expect(other.getByLabel('草稿标题', { exact: false })).toHaveValue(
    '版本冲突自动化测试草稿，非真实赛事',
  )
  await page.getByLabel('草稿标题', { exact: false }).fill('另一个页面已经保存的新标题')
  await page.getByRole('button', { name: '保存草稿', exact: true }).click()
  await expect(page.getByRole('status').filter({ hasText: '草稿已保存' })).toBeVisible()
  await other.getByLabel('草稿标题', { exact: false }).fill('旧页面尚未保存的标题')
  const conflict = other.waitForResponse(
    (response) => response.request().method() === 'PUT' && isDraftAction(response.url()),
  )
  await other.getByRole('button', { name: '保存草稿', exact: true }).click()
  expect((await conflict).status()).toBe(409)
  await expect(other.getByRole('status').filter({ hasText: '本页输入已保留' })).toBeVisible()
  await expect(other.getByLabel('草稿标题', { exact: false })).toHaveValue('旧页面尚未保存的标题')
  await expect(other.getByRole('button', { name: '保存草稿', exact: true })).toBeDisabled()
  await other.screenshot({
    path: 'test-results/competition-draft-conflict-desktop.png',
    fullPage: true,
  })
  await other.getByRole('button', { name: '读取服务器版本（放弃本页修改）', exact: true }).click()
  await expect(other.getByLabel('草稿标题', { exact: false })).toHaveValue(
    '另一个页面已经保存的新标题',
  )
  await expect(other.getByRole('button', { name: '保存草稿', exact: true })).toBeEnabled()
})
