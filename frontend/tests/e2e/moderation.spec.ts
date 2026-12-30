import { openAccountModule, openTeamMenu } from './helpers/account-navigation'
import {
  localReviewer as reviewerPage,
  closeLocalReviewer as closeReviewer,
} from './helpers/local-reviewer'
import { lookup } from 'node:dns/promises'
import { randomUUID } from 'node:crypto'
import { expect, test, type BrowserContext, type Page } from '@playwright/test'

// The persistent demo reviewer must never have its password/cookie recorded in traces.
// Keep business assertions/screenshots. Demo data exercises the workflow, not real source verification.
test.use({ trace: 'off' })
test.describe.configure({ mode: 'serial' })
test.setTimeout(90000)
const site = 'http://127.0.0.1:5173'
let authorContext: BrowserContext
let publicContext: BrowserContext
let author: Page
let publicPage: Page
let scopeId: string
let originalLinkId: string
let originalRegistrationLinkId: string
const originalTitle = `自动化审核演示-${randomUUID()}（非真实赛事）`

// All browser contexts share the local IP. AuthRateLimitFilter starts a new
// 20-action allowance on each UTC minute, including readiness checks.
async function startTeamQuotaWindow() {
  const waitMs = 60_000 - (Date.now() % 60_000) + 250
  test.info().annotations.push({
    type: 'rate-limit-pacing',
    description: 'Start team actions in a fresh server minute',
  })
  await new Promise((resolve) => setTimeout(resolve, waitMs))
}

async function ownerAction(name: string, action: string) {
  const pending = author.waitForResponse(
    (response) =>
      response.request().method() === 'POST' &&
      new URL(response.url()).pathname === `/api/v1/me/competition-drafts/${scopeId}/${action}`,
  )
  await author.getByRole('button', { name, exact: true }).click()
  const response = await pending
  expect(response.status()).toBe(200)
  return (await response.json()).data as {
    revisionId: string
    revisionNo: number
    reviewStatus: string
    publicationStatus: string
  }
}
async function saveTitle(value: string) {
  await author.getByLabel('草稿标题', { exact: false }).fill(value)
  const pending = author.waitForResponse(
    (response) =>
      response.request().method() === 'PUT' &&
      new URL(response.url()).pathname === `/api/v1/me/competition-drafts/${scopeId}`,
  )
  await author.getByRole('button', { name: '保存草稿', exact: true }).click()
  expect((await pending).status()).toBe(200)
  await expect(author.getByRole('status').filter({ hasText: '草稿已保存' })).toBeVisible()
}
async function claim(page: Page, title: string, revisionId: string) {
  await page.goto('/admin/competition-submissions')
  const row = page.getByRole('row').filter({ hasText: title })
  await expect(row).toHaveCount(1)
  const pending = page.waitForResponse(
    (response) =>
      response.request().method() === 'POST' &&
      new URL(response.url()).pathname ===
        `/api/v1/admin/competition-submissions/${revisionId}/claim`,
  )
  await row.getByRole('button', { name: '领取审核', exact: true }).click()
  expect((await pending).status()).toBe(200)
  await expect(page).toHaveURL(new RegExp(`/admin/competition-submissions/${revisionId}$`))
  await expect(page.getByRole('heading', { name: title, exact: true })).toBeVisible()
}
async function approve(page: Page, revisionId: string) {
  const boxes = page.getByRole('checkbox')
  await expect(boxes).toHaveCount(5)
  await expect(page.getByRole('button', { name: '通过审核并公开', exact: true })).toBeDisabled()
  for (const box of await boxes.all()) await box.check()
  const pending = page.waitForResponse(
    (response) =>
      response.request().method() === 'POST' &&
      new URL(response.url()).pathname ===
        `/api/v1/admin/competition-submissions/${revisionId}/approve`,
  )
  await page.getByRole('button', { name: '通过审核并公开', exact: true }).click()
  expect((await pending).status()).toBe(200)
  await expect(
    page.getByText('第' + (await currentRevision()).revisionNo + '版 · 审核通过', { exact: true }),
  ).toBeVisible()
  await expect(
    page.getByRole('status').filter({ hasText: '本版本已通过平台审核并公开。' }),
  ).toBeVisible()
  await expect(page.getByRole('button', { name: '通过审核并公开', exact: true })).toHaveCount(0)
  await expect(page.getByRole('button', { name: '驳回此版本', exact: true })).toHaveCount(0)
}
async function currentRevision() {
  const response = await authorContext.request.get(
    `${site}/api/v1/me/competition-drafts/${scopeId}`,
  )
  expect(response.status()).toBe(200)
  return (await response.json()).data as { revisionNo: number; reviewStatus: string }
}
async function publicStatus(expected: number) {
  const response = await publicContext.request.get(`${site}/api/v1/competitions/${scopeId}`)
  expect(response.status()).toBe(expected)
  return response
}

async function checkReviewedAddress(
  page: Page,
  type: 'ANNOUNCEMENT' | 'REGISTRATION',
  expectedUrl: string,
  revisionId: string,
) {
  const label = type === 'ANNOUNCEMENT' ? '官方公告地址' : '官方报名地址'
  const info = (await (await publicStatus(200)).json()).data
  expect(info.revisionId).toBe(revisionId)
  if (type === 'REGISTRATION') expect(info.registrationStatus).toBe('UNKNOWN')
  const link = info.links.find((item: { type: string }) => item.type === type)
  expect(link).toMatchObject({ type, url: expectedUrl, asciiHost: 'example.com' })
  const panel = page.getByRole('region', { name: '官方来源与入口' })
  const field = panel.getByRole('textbox', { name: label, exact: true })
  await expect(field).toHaveValue(expectedUrl)
  await expect(field).toHaveJSProperty('readOnly', true)
  await expect(field).toHaveId(`official-address-${scopeId}-${link.id}`)
  await expect(panel).toContainText('无需在本站建队')
  await expect(panel).toContainText('复制不计为报名成功')
  await expect(panel.locator('a')).toHaveCount(0)

  // Only the OS clipboard is replaced. Never overwrite the user's clipboard or visit an external site.
  const copied: string[] = []
  const sink = 'copy' + type
  await page.exposeFunction(sink, (text: string) => copied.push(text))
  await page.evaluate((name) => {
    Object.defineProperty(navigator, 'clipboard', {
      configurable: true,
      value: {
        writeText: (window as unknown as Record<string, (text: string) => Promise<void>>)[name],
      },
    })
  }, sink)
  const pages = page.context().pages().length
  await panel.getByRole('button', { name: '复制' + label, exact: true }).click()
  await expect.poll(() => copied).toEqual([expectedUrl])
  await expect(panel.getByRole('status')).toContainText('地址已复制')
  await expect(page).toHaveURL(new RegExp(`/competitions/${scopeId}$`))
  expect(page.context().pages()).toHaveLength(pages)
  await page.screenshot({ path: `test-results/official-address-${type}.png`, fullPage: true })

  // Keep testing the separate target verification API even though the current page only copies text.
  const address = `${site}/api/v1/competition-links/${link.id}`
  let checked = await publicContext.request.get(address)
  for (let attempt = 1; checked.status() === 503 && attempt < 3; attempt++) {
    expect((await checked.json()).code).toBe('LINK_VERIFICATION_UNAVAILABLE')
    test.info().annotations.push({ type: 'external-dns-retry', description: `attempt ${attempt}` })
    await new Promise((resolve) => setTimeout(resolve, 10000))
    checked = await publicContext.request.get(address)
  }
  // Some local proxies map example.com to the benchmarking range. The server must
  // reject that address, while a normal public resolution must yield the exact URL.
  const addresses = await lookup('example.com', { all: true })
  if (addresses.some(({ address }) => /^198[.](18|19)[.]/.test(address))) {
    expect(checked.status()).toBe(409)
    expect((await checked.json()).code).toBe('LINK_TARGET_BLOCKED')
    test.info().annotations.push({ type: 'reserved-dns', description: 'Blocked 198.18.0.0/15' })
    return link.id as string
  }
  expect(checked.status()).toBe(200)
  const destination = (await checked.json()).data
  expect(destination).toMatchObject({ id: link.id, type, revisionId, url: expectedUrl })
  if (type === 'REGISTRATION') {
    expect(destination.registrationStatus).toBe('UNKNOWN')
  }
  return link.id as string
}

test.beforeAll(async ({ browser }) => {
  authorContext = await browser.newContext({ viewport: { width: 1440, height: 1000 } })
  publicContext = await browser.newContext({ viewport: { width: 1440, height: 1000 } })
  author = await authorContext.newPage()
  publicPage = await publicContext.newPage()
  const email = `moderation-browser-${randomUUID()}@example.test`,
    password = `Moderation-${randomUUID()}`
  await author.goto('/register')
  await author.getByLabel('昵称', { exact: false }).fill('自动化投稿流程测试者')
  await author.getByLabel('邮箱', { exact: false }).fill(email)
  await author.getByLabel('密码', { exact: false }).fill(password)
  await author.getByText('我已满 18 岁，了解当前仅为本地测试版本', { exact: true }).click()
  await author.getByRole('button', { name: '创建账号', exact: true }).click()
  await expect(author).toHaveURL(/\/login\?registered=1/)
  await author.getByLabel('邮箱', { exact: false }).fill(email)
  await author.getByLabel('密码', { exact: false }).fill(password)
  await author.getByRole('button', { name: '登录', exact: true }).click()
  await expect(author).toHaveURL(/\/account$/)
})
test.afterAll(async () => {
  await authorContext?.close()
  await publicContext?.close()
})

test('two real accounts submit, claim, approve and receive a private result notification', async ({
  browser,
}) => {
  await author.goto('/account/competition-drafts/new')
  await author
    .getByLabel('赛事系列名称', { exact: false })
    .fill(`自动化审核演示系列-${randomUUID()}`)
  await author.getByLabel('主办方名称', { exact: false }).fill('自动化测试机构（非真实主办方）')
  await author.getByLabel('届次代码', { exact: false }).fill('2026')
  await author.getByLabel('届次名称', { exact: false }).fill('2026演示届')
  await author.getByLabel('草稿标题', { exact: false }).fill(originalTitle)
  await author.getByLabel('竞赛分类', { exact: false }).selectOption('TECHNOLOGY')
  await author
    .getByLabel('赛事简介', { exact: true })
    .fill('自动化流程演示，不是真实赛事、核验或官方认证。')
  await author
    .getByLabel('参赛资格原文或说明', { exact: false })
    .fill('自动化测试资格说明，参赛仍需向主办方核实。')
  await author.getByLabel('参赛方式', { exact: false }).selectOption('INDIVIDUAL')
  await author.getByLabel('举办方式', { exact: false }).selectOption('ONLINE')
  await author
    .getByLabel('官方公告链接', { exact: false })
    .fill('https://example.com/moderation-test-notice')
  await author
    .getByLabel('官方报名链接', { exact: false })
    .fill('https://example.com/moderation-test-registration')
  const created = author.waitForResponse(
    (response) =>
      response.request().method() === 'POST' &&
      new URL(response.url()).pathname === '/api/v1/me/competition-drafts',
  )
  await author.getByRole('button', { name: '创建并保存草稿', exact: true }).click()
  const response = await created
  expect(response.status()).toBe(201)
  scopeId = (await response.json()).data.id as string
  await expect(author).toHaveURL(new RegExp(`/account/competition-drafts/${scopeId}$`))
  await expect(author.getByLabel('草稿标题', { exact: false })).toHaveValue(originalTitle)
  await publicStatus(404)
  const submitted = await ownerAction('提交审核', 'submit')
  expect(submitted.reviewStatus).toBe('PENDING')
  await expect(author.getByRole('button', { name: '撤回审核', exact: true })).toBeVisible()
  await publicStatus(404)
  const review = await reviewerPage(browser)
  try {
    await claim(review.page, originalTitle, submitted.revisionId)
    await approve(review.page, submitted.revisionId)
    expect((await (await publicStatus(200)).json()).data.content.title).toBe(originalTitle)
    await publicPage.goto(`/competitions/${scopeId}`)
    await expect(
      publicPage.getByRole('heading', { name: originalTitle, exact: true }),
    ).toBeVisible()
    await expect(
      publicPage.getByText('已公开 · 第1版 · 平台审核不是官方认证', { exact: true }),
    ).toBeVisible()
    await expect(
      publicPage.locator('a[href="https://example.com/moderation-test-notice"]'),
    ).toHaveCount(0)
    originalLinkId = await checkReviewedAddress(
      publicPage,
      'ANNOUNCEMENT',
      'https://example.com/moderation-test-notice',
      submitted.revisionId,
    )
    originalRegistrationLinkId = await checkReviewedAddress(
      publicPage,
      'REGISTRATION',
      'https://example.com/moderation-test-registration',
      submitted.revisionId,
    )
    // Public search persists filters in the URL and never changes the public version source.
    await publicPage.goto('/competitions')
    await publicPage.getByLabel('关键词', { exact: true }).fill(originalTitle)
    await publicPage.getByLabel('竞赛分类', { exact: false }).selectOption('TECHNOLOGY')
    await publicPage.getByLabel('参赛方式', { exact: false }).selectOption('INDIVIDUAL')
    await publicPage.getByLabel('报名时间状态', { exact: false }).selectOption('UNKNOWN')
    await publicPage.getByRole('button', { name: '搜索赛事', exact: true }).click()
    await expect(publicPage).toHaveURL(/q=/)
    await expect(publicPage.getByRole('link', { name: originalTitle, exact: true })).toBeVisible()
    await publicPage.reload()
    await expect(publicPage.getByLabel('关键词', { exact: true })).toHaveValue(originalTitle)
    await expect(publicPage.getByRole('link', { name: originalTitle, exact: true })).toBeVisible()
    await publicPage.getByLabel('关键词', { exact: true }).fill(`无此测试赛事-${randomUUID()}`)
    await publicPage.getByRole('button', { name: '搜索赛事', exact: true }).click()
    await expect(
      publicPage.getByRole('heading', { name: '没有符合条件的公开赛事', exact: true }),
    ).toBeVisible()
    await publicPage.goBack()
    await expect(publicPage.getByLabel('关键词', { exact: true })).toHaveValue(originalTitle)
    await expect(publicPage.getByRole('link', { name: originalTitle, exact: true })).toBeVisible()
    expect(
      await publicPage.evaluate(() => document.documentElement.scrollWidth > window.innerWidth),
    ).toBe(false)
    await publicPage.screenshot({
      path: 'test-results/discovery-search-desktop.png',
      fullPage: true,
    })
    await publicPage.goto(`/competitions/${scopeId}`)
    await expect(publicPage.getByRole('link', { name: '登录后收藏', exact: true })).toBeVisible()
    await author.goto(`/competitions/${scopeId}`)
    const favorite = author.waitForResponse(
      (item) =>
        item.request().method() === 'PUT' &&
        new URL(item.url()).pathname === `/api/v1/me/competition-favorites/${scopeId}`,
    )
    await author.getByRole('button', { name: '收藏赛事', exact: true }).click()
    expect((await favorite).status()).toBe(200)
    await expect(author.getByRole('button', { name: '取消收藏', exact: true })).toBeVisible()
    await author.reload()
    await expect(author.getByRole('button', { name: '取消收藏', exact: true })).toBeVisible()
    await author.goto('/account/competition-favorites')
    await expect(author.getByRole('link', { name: originalTitle, exact: true })).toBeVisible()
    expect(
      await author.evaluate(() => document.documentElement.scrollWidth > window.innerWidth),
    ).toBe(false)
    await author.screenshot({
      path: 'test-results/competition-favorites-desktop.png',
      fullPage: true,
    })
    await author.goto('/notifications')
    const approved = author.locator('.notification-list li').filter({ hasText: '赛事审核通过' })
    await expect(approved).toHaveCount(1)
    const read = author.waitForResponse(
      (item) =>
        item.request().method() === 'PUT' &&
        /\/notifications\/\d+\/read$/.test(new URL(item.url()).pathname),
    )
    await approved.getByRole('button', { name: '标为已读', exact: true }).click()
    expect((await read).status()).toBe(200)
    await expect(approved).toContainText('已读')
    expect(
      await publicPage.evaluate(() => document.documentElement.scrollWidth > window.innerWidth),
    ).toBe(false)
    expect(
      await review.page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth),
    ).toBe(false)
    await publicPage.screenshot({
      path: 'test-results/moderation-public-desktop.png',
      fullPage: true,
    })
    await review.page.screenshot({
      path: 'test-results/moderation-review-desktop.png',
      fullPage: true,
    })
    await author.screenshot({
      path: 'test-results/moderation-notifications-desktop.png',
      fullPage: true,
    })
  } finally {
    await closeReviewer(review.context)
  }
})

test('published revision stays suspended through withdrawal and rejection until a reviewed replacement is approved', async ({
  browser,
}) => {
  await author.goto(`/account/competition-drafts/${scopeId}`)
  await ownerAction('创建新修订', 'revisions')
  await expect(
    author.getByText('当前修订仍未公开，赛事展示的是旧已审版。', { exact: false }),
  ).toBeVisible()
  const revisedTitle = `复审暂停演示-${randomUUID()}（非真实赛事）`
  await saveTitle(revisedTitle)
  expect((await (await publicStatus(200)).json()).data.content.title).toBe(originalTitle)
  await ownerAction('提交审核', 'submit')
  await expect(
    author.getByText('当前修订：待审核 · 赛事整体：暂停公开', { exact: true }),
  ).toBeVisible()
  await publicStatus(404)
  await publicPage.goto(`/competitions?q=${encodeURIComponent(revisedTitle)}`)
  expect(
    (
      await publicContext.request.get(
        `${site}/api/v1/competition-links/${originalRegistrationLinkId}`,
      )
    ).status(),
  ).toBe(404)
  expect(
    (
      await publicContext.request.get(`${site}/api/v1/competition-links/${originalLinkId}`)
    ).status(),
  ).toBe(404)
  await expect(
    publicPage.getByRole('heading', { name: '没有符合条件的公开赛事', exact: true }),
  ).toBeVisible()
  await author.goto('/account/competition-favorites')
  await expect(author.getByRole('heading', { name: '赛事暂不可查看', exact: true })).toBeVisible()
  await expect(author.getByRole('link', { name: originalTitle, exact: true })).toHaveCount(0)
  await expect(author.getByRole('button', { name: '取消收藏', exact: true })).toBeVisible()
  expect(
    await author.evaluate(() => document.documentElement.scrollWidth > window.innerWidth),
  ).toBe(false)
  await author.screenshot({
    path: 'test-results/competition-favorites-unavailable-desktop.png',
    fullPage: true,
  })
  await author.goto(`/account/competition-drafts/${scopeId}`)
  await ownerAction('撤回审核', 'withdraw')
  await expect(author.getByRole('button', { name: '创建新修订', exact: true })).toBeVisible()
  await publicStatus(404)
  await ownerAction('创建新修订', 'revisions')
  const rejectedRevision = await ownerAction('提交审核', 'submit')
  const review = await reviewerPage(browser)
  try {
    await claim(review.page, revisedTitle, rejectedRevision.revisionId)
    await review.page
      .getByLabel('驳回理由', { exact: false })
      .fill('自动化测试：需要补充来源说明，并非真实审核判断。')
    const rejected = review.page.waitForResponse(
      (response) =>
        response.request().method() === 'POST' &&
        new URL(response.url()).pathname ===
          `/api/v1/admin/competition-submissions/${rejectedRevision.revisionId}/reject`,
    )
    await review.page.getByRole('button', { name: '驳回此版本', exact: true }).click()
    expect((await rejected).status()).toBe(200)
    await publicStatus(404)
    await author.goto(`/account/competition-drafts/${scopeId}`)
    await expect(author.getByText(/审核意见：自动化测试/)).toBeVisible()
    await ownerAction('创建新修订', 'revisions')
    const restoredTitle = `已复审恢复演示-${randomUUID()}（非真实赛事）`
    await saveTitle(restoredTitle)
    const restored = await ownerAction('提交审核', 'submit')
    expect(restored.revisionNo).toBe(4)
    await claim(review.page, restoredTitle, restored.revisionId)
    await approve(review.page, restored.revisionId)
    const published = (await (await publicStatus(200)).json()).data
    expect(published.revisionNo).toBe(4)
    expect(published.content.title).toBe(restoredTitle)
    await publicPage.goto(`/competitions/${scopeId}`)
    await expect(
      publicPage.getByRole('heading', { name: restoredTitle, exact: true }),
    ).toBeVisible()
    await expect(
      publicPage.getByText('已公开 · 第4版 · 平台审核不是官方认证', { exact: true }),
    ).toBeVisible()
    await author.goto('/account/competition-favorites')
    await expect(author.getByRole('link', { name: restoredTitle, exact: true })).toBeVisible()
    await expect(author.getByRole('link', { name: originalTitle, exact: true })).toHaveCount(0)
    const removed = author.waitForResponse(
      (item) =>
        item.request().method() === 'DELETE' &&
        new URL(item.url()).pathname === `/api/v1/me/competition-favorites/${scopeId}`,
    )
    await author.getByRole('button', { name: '取消收藏', exact: true }).click()
    expect((await removed).status()).toBe(200)
    await expect(author.getByRole('heading', { name: '暂无收藏', exact: true })).toBeVisible()
    await author.reload()
    await expect(author.getByRole('heading', { name: '暂无收藏', exact: true })).toBeVisible()
  } finally {
    await closeReviewer(review.context)
  }
})

async function submitLead() {
  await author.goto('/account/competition-leads')
  await author.getByLabel('来源网址').fill(`https://example.com/lead-test-${randomUUID()}`)
  await author
    .getByLabel('线索说明', { exact: true })
    .fill('自动化线索流程演示，不是真实赛事或人工核验。')
  const pending = author.waitForResponse(
    (response) =>
      response.request().method() === 'POST' &&
      new URL(response.url()).pathname === '/api/v1/competition-leads',
  )
  await author.getByRole('button', { name: '提交线索', exact: true }).click()
  const response = await pending
  expect(response.status()).toBe(201)
  const id = (await response.json()).data.id as string
  await expect(author).toHaveURL(new RegExp(`/account/competition-leads/${id}$`))
  await expect(author.getByRole('heading', { name: '待处理 · 第1版', exact: true })).toBeVisible()
  return id
}
test('private lead is claimed, rejected and delivered through a private notification', async ({
  browser,
}) => {
  const id = await submitLead()
  expect((await publicContext.request.get(`/api/v1/me/competition-leads/${id}`)).status()).toBe(401)
  expect((await authorContext.request.get('/api/v1/admin/competition-leads')).status()).toBe(403)
  const review = await reviewerPage(browser)
  try {
    await claimLead(review.page, id)
    await expect(review.page.locator('.lead-source')).toContainText(
      'https://example.com/lead-test-',
    )
    await expect(review.page.locator('.lead-source a')).toHaveCount(0)
    await review.page.screenshot({
      path: 'test-results/lead-review-desktop.png',
      fullPage: true,
      animations: 'disabled',
    })
    await finishLead(review.page, id, '自动化未采纳原因：演示线索，无真实赛事核验。')
    await author.goto('/notifications')
    const notification = author
      .locator('.notification-list li')
      .filter({ hasText: '赛事线索处理结果' })
    await expect(notification).toHaveCount(1)
    await notification.getByRole('link', { name: '查看相关事项' }).click()
    await expect(author).toHaveURL(new RegExp(`/account/competition-leads/${id}$`))
    await expect(author.getByRole('heading', { name: '未采纳 · 第3版', exact: true })).toBeVisible()
    await expect(
      author.getByText('自动化未采纳原因：演示线索，无真实赛事核验。', { exact: true }),
    ).toBeVisible()
    await author.reload()
    await expect(author.getByRole('heading', { name: '未采纳 · 第3版', exact: true })).toBeVisible()
    await author.screenshot({
      path: 'test-results/lead-result-desktop.png',
      fullPage: true,
      animations: 'disabled',
    })
    for (const page of [author, review.page]) {
      expect(
        await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth),
      ).toBe(false)
      const links = page.locator('.main-nav a')
      for (const link of await links.all())
        expect(await link.evaluate((el) => el.getBoundingClientRect().height)).toBeLessThanOrEqual(
          88,
        )
    }
  } finally {
    await closeReviewer(review.context)
  }
})
test('lead associates with the separately submitted and approved demonstration competition', async ({
  browser,
}) => {
  const id = await submitLead()
  const review = await reviewerPage(browser)
  try {
    await claimLead(review.page, id)
    await review.page.getByLabel('处理方式').selectOption('RESOLVED')
    await review.page.getByLabel('已公开赛事编号').fill(scopeId)
    await finishLead(review.page, id, '自动化关联演示；仅验证站内审核流程，不代表人工来源核实。')
    await author.reload()
    await expect(
      author.getByRole('heading', { name: '已关联赛事 · 第3版', exact: true }),
    ).toBeVisible()
    const publicRead = author.waitForResponse(
      (response) =>
        response.request().method() === 'GET' &&
        new URL(response.url()).pathname === `/api/v1/competitions/${scopeId}`,
    )
    await author.getByRole('link', { name: '查看关联的已审赛事' }).click()
    await expect(author).toHaveURL(new RegExp(`/competitions/${scopeId}$`))
    const response = await publicRead
    expect(response.status()).toBe(200)
    const published = (await response.json()).data
    expect(published.id).toBe(scopeId)
    expect(published.revisionNo).toBe(4)
    await expect(author.getByText(published.content.title, { exact: true })).toBeVisible()
    await expect(
      author.getByText('已公开 · 第4版 · 平台审核不是官方认证', { exact: true }),
    ).toBeVisible()
  } finally {
    await closeReviewer(review.context)
  }
})
async function claimLead(page: Page, id: string) {
  await page.goto('/admin/competition-leads')
  const row = page.locator('.notification-list li').filter({ hasText: `线索 #${id} ·` })
  await expect(row).toHaveCount(1)
  const pending = page.waitForResponse(
    (response) =>
      response.request().method() === 'POST' &&
      new URL(response.url()).pathname === `/api/v1/admin/competition-leads/${id}/claim`,
  )
  await row.getByRole('button', { name: '领取线索', exact: true }).click()
  expect((await pending).status()).toBe(200)
  await expect(page).toHaveURL(new RegExp(`/admin/competition-leads/${id}$`))
  await expect(page.getByRole('heading', { name: '处理中 · 第2版', exact: true })).toBeVisible()
}
async function finishLead(page: Page, id: string, note: string) {
  await page.getByLabel('处理说明（提交者可见）').fill(note)
  const pending = page.waitForResponse(
    (response) =>
      response.request().method() === 'POST' &&
      new URL(response.url()).pathname === `/api/v1/admin/competition-leads/${id}/decide`,
  )
  await page.getByRole('button', { name: '确认处理', exact: true }).click()
  expect((await pending).status()).toBe(200)
  await expect(page.getByRole('status').filter({ hasText: '处理结果已保存' })).toBeVisible()
}

test('registration suspension and removal are independently reviewed content revisions', async ({
  browser,
}) => {
  const review = await reviewerPage(browser)
  try {
    for (const [flag, expected] of [
      ['SUSPENDED', 'SUSPENDED'],
      ['UNREPORTED', 'UNKNOWN'],
    ] as const) {
      await author.goto(`/account/competition-drafts/${scopeId}`)
      await ownerAction('创建新修订', 'revisions')
      const title = await author.getByLabel('草稿标题', { exact: false }).inputValue()
      await author.getByLabel('报名暂停记录', { exact: false }).selectOption(flag)
      await saveTitle(title)
      await author.reload()
      await expect(author.getByLabel('报名暂停记录', { exact: false })).toHaveValue(flag)
      const submitted = await ownerAction('提交审核', 'submit')
      expect(
        (await publicContext.request.get(`${site}/api/v1/competitions/${scopeId}`)).status(),
      ).toBe(404)
      await claim(review.page, title, submitted.revisionId)
      await expect(
        review.page.getByText(
          flag === 'SUSPENDED'
            ? '本版本记录：官方公告暂停报名'
            : '本版本未记录暂停；报名仍需核对时间与官方要求',
          { exact: true },
        ),
      ).toBeVisible()
      await approve(review.page, submitted.revisionId)
      const response = await publicContext.request.get(`${site}/api/v1/competitions/${scopeId}`)
      expect(response.status()).toBe(200)
      expect((await response.json()).data.registrationStatus).toBe(expected)
      await publicPage.goto(`/competitions/${scopeId}`)
      await expect(
        publicPage.getByText('已公开 · 第' + submitted.revisionNo + '版 · 平台审核不是官方认证', {
          exact: true,
        }),
      ).toBeVisible()
      if (flag === 'SUSPENDED') {
        await expect(
          publicPage.getByText('官方公告暂停报名（已审记录）', { exact: true }),
        ).toBeVisible()
        await publicPage.screenshot({
          path: 'test-results/registration-suspended-desktop.png',
          fullPage: true,
          animations: 'disabled',
        })
      }
    }
  } finally {
    await closeReviewer(review.context)
  }
})

test('event progress records and clearing are reviewed without inferring registration or awards', async ({
  browser,
}) => {
  const review = await reviewerPage(browser)
  try {
    for (const progress of ['CANCELLED', 'UNREPORTED'] as const) {
      await author.goto(`/account/competition-drafts/${scopeId}`)
      await ownerAction('创建新修订', 'revisions')
      const title = await author.getByLabel('草稿标题', { exact: false }).inputValue()
      await author.getByLabel('赛事进行状态记录', { exact: false }).selectOption(progress)
      await saveTitle(title)
      await author.reload()
      await expect(author.getByLabel('赛事进行状态记录', { exact: false })).toHaveValue(progress)
      const submitted = await ownerAction('提交审核', 'submit')
      expect(
        (await publicContext.request.get(`${site}/api/v1/competitions/${scopeId}`)).status(),
      ).toBe(404)
      await claim(review.page, title, submitted.revisionId)
      await expect(review.page.locator('.event-progress-notice').first()).toContainText(
        progress === 'CANCELLED' ? '已取消（来源记录）' : '未记录／待核实',
      )
      await approve(review.page, submitted.revisionId)
      const response = await publicContext.request.get(`${site}/api/v1/competitions/${scopeId}`)
      expect(response.status()).toBe(200)
      const published = (await response.json()).data
      expect(published.content.eventProgress).toBe(progress)
      expect(published.registrationStatus).toBe('UNKNOWN')
      await publicPage.goto(`/competitions?q=${encodeURIComponent(title)}`)
      await publicPage
        .getByLabel('赛事进行状态（已审来源记录）', { exact: true })
        .selectOption(progress)
      await publicPage.getByRole('button', { name: '搜索赛事', exact: true }).click()
      await expect(publicPage).toHaveURL(new RegExp(`eventProgress=${progress}`))
      await expect(publicPage.locator('.public-competition-list')).toContainText(title)
      await publicPage.reload()
      await expect(
        publicPage.getByLabel('赛事进行状态（已审来源记录）', { exact: true }),
      ).toHaveValue(progress)
      await publicPage.screenshot({
        path: 'test-results/progress-filter-desktop.png',
        fullPage: true,
        animations: 'disabled',
      })
      await publicPage
        .getByLabel('赛事进行状态（已审来源记录）', { exact: true })
        .selectOption('ONGOING')
      await publicPage.getByRole('button', { name: '搜索赛事', exact: true }).click()
      await expect(
        publicPage.getByRole('heading', { name: '没有符合条件的公开赛事' }),
      ).toBeVisible()
      await publicPage.goto(`/competitions/${scopeId}`)
      await expect(publicPage.locator('.event-progress-notice').first()).toContainText(
        progress === 'CANCELLED' ? '已取消（来源记录）' : '未记录／待核实',
      )
      if (progress === 'CANCELLED') {
        await expect(publicPage.locator('.event-progress-notice').first()).toContainText(
          '原报名时间不能作为继续参赛或报名的依据',
        )
        await publicPage.screenshot({
          path: 'test-results/event-cancelled-desktop.png',
          fullPage: true,
          animations: 'disabled',
        })
      }
    }
  } finally {
    await closeReviewer(review.context)
  }
})

test('archive cancels pending review and release requires a fresh independently approved submission', async ({
  browser,
}) => {
  await author.goto(`/account/competition-drafts/${scopeId}`)
  await ownerAction('创建新修订', 'revisions')
  await ownerAction('提交审核', 'submit')
  const review = await reviewerPage(browser)
  try {
    await review.page.goto(`/admin/competition-publication/${scopeId}`)
    await expect(
      review.page.getByRole('heading', { name: `赛事公开管理 #${scopeId}`, exact: true }),
    ).toBeVisible()
    await review.page
      .getByLabel('处理说明（会通过通知发给投稿人）')
      .fill('自动化归档演示：停止展示，不是真实举报或运营核验。')
    await review.page.getByRole('checkbox').check()
    const archive = review.page.waitForResponse(
      (r) =>
        r.request().method() === 'POST' &&
        new URL(r.url()).pathname === `/api/v1/admin/competition-publication/${scopeId}/archive`,
    )
    await review.page.getByRole('button', { name: '归档并停止公开', exact: true }).click()
    expect((await archive).status()).toBe(200)
    await expect(
      review.page.getByRole('status').filter({ hasText: '已归档，公开入口停止展示。' }),
    ).toBeVisible()
    await publicStatus(404)
    await publicPage.goto(`/competitions/${scopeId}`)
    await expect(publicPage.getByRole('heading', { name: '赛事已归档', exact: true })).toBeVisible()
    await expect(
      publicPage.getByText('自动化归档演示：停止展示，不是真实举报或运营核验。', { exact: true }),
    ).toHaveCount(0)
    await publicPage.screenshot({
      path: 'test-results/public-unavailable-desktop.png',
      fullPage: true,
      animations: 'disabled',
    })
    await review.page.screenshot({
      path: 'test-results/publication-archived-desktop.png',
      fullPage: true,
      animations: 'disabled',
    })
    await author.reload()
    await expect(
      author.getByText('当前修订：已撤回 · 赛事整体：已归档', { exact: true }),
    ).toBeVisible()
    await expect(author.locator('.owner-publication-history')).toContainText(
      '自动化归档演示：停止展示，不是真实举报或运营核验。',
    )
    expect(
      (
        await review.page.request.get(
          `${site}/api/v1/me/competition-drafts/${scopeId}/publication-history`,
        )
      ).status(),
    ).toBe(404)
    await ownerAction('创建新修订', 'revisions')
    await expect(author.getByRole('button', { name: '提交审核', exact: true })).toBeDisabled()
    const appealPanel = author.locator('.owner-archive-appeals')
    await appealPanel
      .getByLabel('申诉说明（仅文字，最多2000字符）', { exact: true })
      .fill('自动化申诉演示：补充事实说明，不是真实运营申诉。')
    await appealPanel.getByRole('checkbox').check()
    const appealResponse = author.waitForResponse(
      (r) =>
        r.request().method() === 'POST' &&
        new URL(r.url()).pathname === `/api/v1/me/competition-drafts/${scopeId}/archive-appeals`,
    )
    await appealPanel.getByRole('button', { name: '提交归档申诉', exact: true }).click()
    expect((await appealResponse).status()).toBe(200)
    await expect(appealPanel).toContainText('待处理')
    await expect(appealPanel.locator('form')).toHaveCount(0)
    await publicStatus(404)
    expect(
      (
        await review.page.request.get(
          `${site}/api/v1/me/competition-drafts/${scopeId}/archive-appeals`,
        )
      ).status(),
    ).toBe(404)
    await appealPanel.screenshot({
      path: 'test-results/archive-appeal-submitted-desktop.png',
      animations: 'disabled',
    })
    await author.goto('/notifications')
    await expect(
      author.locator('.notification-list li').filter({ hasText: '赛事已归档' }),
    ).toHaveCount(1)
    await review.page.reload()
    await review.page
      .getByLabel('处理说明（会通过通知发给投稿人）')
      .fill('自动化解除归档演示：仍需重新提交审核。')
    await review.page.getByRole('checkbox').check()
    const release = review.page.waitForResponse(
      (r) =>
        r.request().method() === 'POST' &&
        new URL(r.url()).pathname === `/api/v1/admin/competition-publication/${scopeId}/release`,
    )
    await review.page.getByRole('button', { name: '解除归档并等待复审', exact: true }).click()
    expect((await release).status()).toBe(200)
    await expect(review.page.getByRole('status').filter({ hasText: '仍暂停公开' })).toBeVisible()
    await publicStatus(404)
    await publicPage.getByRole('button', { name: '重新查看', exact: true }).click()
    await expect(
      publicPage.getByRole('heading', { name: '赛事信息正在复核', exact: true }),
    ).toBeVisible()
    await author.goto(`/account/competition-drafts/${scopeId}`)
    const title = await author.getByLabel('草稿标题', { exact: false }).inputValue()
    await expect(author.locator('.owner-publication-history')).toContainText(
      '自动化解除归档演示：仍需重新提交审核。',
    )
    await expect(author.locator('.owner-publication-history li').first()).toContainText(
      '处理记录 #2',
    )
    await author.locator('.owner-publication-history').screenshot({
      path: 'test-results/owner-publication-history-desktop.png',
      animations: 'disabled',
    })
    const submitted = await ownerAction('提交审核', 'submit')
    await claim(review.page, title, submitted.revisionId)
    await approve(review.page, submitted.revisionId)
    expect((await (await publicStatus(200)).json()).data.revisionNo).toBe(submitted.revisionNo)
    await publicPage.getByRole('button', { name: '重新查看', exact: true }).click()
    await expect(publicPage.getByText(title, { exact: true })).toBeVisible()
    await expect(
      publicPage.getByRole('heading', { name: '赛事信息正在复核', exact: true }),
    ).toHaveCount(0)
    await review.page.goto(`/admin/competition-publication/${scopeId}`)
    await expect(review.page.getByText('已公开 · 管理版本2', { exact: true })).toBeVisible()
  } finally {
    await closeReviewer(review.context)
  }
})

test('independent appeal review closes changed archives, rejects supplements and supports only to suspension', async ({
  browser,
}) => {
  const original = await reviewerPage(browser)
  const independent = await reviewerPage(browser, 'appeal')
  async function processTicket(ticketId: string, decision: string, reason: string) {
    await independent.page.goto(`/admin/archive-appeals/${ticketId}`)
    await expect(
      independent.page.getByRole('heading', { name: `独立复核申诉 #${ticketId}`, exact: true }),
    ).toBeVisible()
    await independent.page.getByLabel('复核结果', { exact: true }).selectOption(decision)
    await independent.page
      .getByLabel('处理说明（投稿人可见，最多800字符）', { exact: true })
      .fill(reason)
    await independent.page.getByRole('checkbox').check()
    const response = independent.page.waitForResponse(
      (r) =>
        r.request().method() === 'POST' &&
        new URL(r.url()).pathname === `/api/v1/admin/archive-appeals/${ticketId}/decision`,
    )
    await independent.page.getByRole('button', { name: '保存复核结果', exact: true }).click()
    const result = await response
    expect(result.status()).toBe(200)
    await expect(
      independent.page.getByRole('status').filter({ hasText: '处理结果已保存并通知投稿人' }),
    ).toBeVisible()
    return (await result.json()).data as { state: string; publicationStatus: string }
  }
  async function submitAppeal(reason: string) {
    await author.goto(`/account/competition-drafts/${scopeId}`)
    const panel = author.locator('.owner-archive-appeals')
    await panel.getByLabel('申诉说明（仅文字，最多2000字符）', { exact: true }).fill(reason)
    await panel.getByRole('checkbox').check()
    const response = author.waitForResponse(
      (r) =>
        r.request().method() === 'POST' &&
        new URL(r.url()).pathname === `/api/v1/me/competition-drafts/${scopeId}/archive-appeals`,
    )
    await panel.getByRole('button', { name: '提交归档申诉', exact: true }).click()
    const result = await response
    expect(result.status()).toBe(200)
    await expect(panel).toContainText('待处理')
    return String((await result.json()).data.id)
  }
  try {
    const previous = await authorContext.request.get(
      `${site}/api/v1/me/competition-drafts/${scopeId}/archive-appeals`,
    )
    expect(previous.status()).toBe(200)
    const oldId = String((await previous.json()).data.items[0].id)
    expect(
      (await original.page.request.get(`${site}/api/v1/admin/archive-appeals/${oldId}`)).status(),
    ).toBe(404)
    const closed = await processTicket(
      oldId,
      'CLOSED_CHANGED',
      '自动化独立复核演示：原归档已被解除，仅结束旧申诉，不判原申诉对错。',
    )
    expect(closed.state).toBe('CLOSED_CHANGED')
    expect(closed.publicationStatus).toBe('PUBLISHED')
    await original.page.goto(`/admin/competition-publication/${scopeId}`)
    await original.page
      .getByLabel('处理说明（会通过通知发给投稿人）')
      .fill('自动化归档复核闭环演示：非真实运营处置。')
    await original.page.getByRole('checkbox').check()
    const archive = original.page.waitForResponse(
      (r) =>
        r.request().method() === 'POST' &&
        new URL(r.url()).pathname === `/api/v1/admin/competition-publication/${scopeId}/archive`,
    )
    await original.page.getByRole('button', { name: '归档并停止公开', exact: true }).click()
    expect((await archive).status()).toBe(200)
    const rejectedId = await submitAppeal('自动化申诉：初次事实说明，非真实事件。')
    expect(
      (
        await original.page.request.get(`${site}/api/v1/admin/archive-appeals/${rejectedId}`)
      ).status(),
    ).toBe(404)
    const rejected = await processTicket(
      rejectedId,
      'REJECTED',
      '自动化独立复核：本次说明不足，可补充后再次提交。',
    )
    expect(rejected.state).toBe('REJECTED')
    expect(rejected.publicationStatus).toBe('ARCHIVED')
    await publicStatus(404)
    const supportedId = await submitAppeal('自动化申诉：补充新事实，非真实事件。')
    const supported = await processTicket(
      supportedId,
      'SUPPORTED',
      '自动化独立复核支持：仅解除归档，最新内容仍需重新审核。',
    )
    expect(supported.state).toBe('SUPPORTED')
    expect(supported.publicationStatus).toBe('SUSPENDED')
    await publicStatus(404)
    await independent.page.screenshot({
      path: 'test-results/archive-appeal-review-desktop.png',
      fullPage: true,
      animations: 'disabled',
    })
    await author.goto(`/account/competition-drafts/${scopeId}`)
    await expect(author.locator('.owner-archive-appeals')).toContainText('支持申诉（仍须内容复审）')
    await ownerAction('创建新修订', 'revisions')
    const title = await author.getByLabel('草稿标题', { exact: false }).inputValue()
    const submitted = await ownerAction('提交审核', 'submit')
    await claim(original.page, title, submitted.revisionId)
    await approve(original.page, submitted.revisionId)
    expect((await publicStatus(200)).status()).toBe(200)
    await author.goto('/notifications')
    await expect(
      author.locator('.notification-list').filter({ hasText: '归档申诉处理结果' }),
    ).toBeVisible()
  } finally {
    await closeReviewer(original.context)
    await closeReviewer(independent.context)
  }
})

test('private team pages preserve membership and submit, freeze, withdraw and retain recruitment snapshots', async ({
  browser,
}) => {
  // Leave a fresh quota for the initial draft, revision and two review cycles.
  // Later team operations retain their bounded Retry-After and same-key checks.
  test.setTimeout(540000)
  await startTeamQuotaWindow()
  await author.goto(`/account/competition-drafts/${scopeId}`)
  await ownerAction('创建新修订', 'revisions')
  const csrf = (await (await author.request.get('/api/v1/auth/csrf')).json()).data as {
    headerName: string
    token: string
  }
  const draft = (
    await (await author.request.get(`/api/v1/me/competition-drafts/${scopeId}`)).json()
  ).data
  const updated = await author.request.put(`/api/v1/me/competition-drafts/${scopeId}`, {
    headers: { [csrf.headerName]: csrf.token },
    data: {
      expectedVersion: draft.version,
      content: {
        ...draft.content,
        entryMode: 'TEAM',
        minMembers: 2,
        maxMembers: 5,
        registrationOpensAt: new Date(Date.now() - 3600000).toISOString(),
        registrationClosesAt: new Date(Date.now() + 7 * 86400000).toISOString(),
        registrationSuspension: 'UNREPORTED',
        eventProgress: 'SCHEDULED',
        startsAt: null,
        endsAt: null,
      },
    },
  })
  expect(updated.status()).toBe(200)
  await author.goto(`/account/competition-drafts/${scopeId}`)
  const title = await author.getByLabel('草稿标题', { exact: false }).inputValue()
  const submitted = await ownerAction('提交审核', 'submit')
  const reviewer = await reviewerPage(browser)
  try {
    await claim(reviewer.page, title, submitted.revisionId)
    await approve(reviewer.page, submitted.revisionId)
    await author.goto(`/competitions/${scopeId}`)
    await author.getByRole('link', { name: '创建私有团队', exact: true }).click()
    const teamName = `自动化私有团队-${randomUUID()}（非真实招募）`
    async function createTeam() {
      await author.getByLabel('团队名称', { exact: true }).fill(teamName)
      await author
        .getByLabel('合作目标', { exact: true })
        .fill('仅验证创建及资格释放，不是真实队员招募。')
      await author.getByLabel('目标容量', { exact: false }).fill('3')
      const local = await author.evaluate(() => {
        const d = new Date(Date.now() + 86400000)
        const pad = (n: number) => String(n).padStart(2, '0')
        return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`
      })
      await author.getByLabel('招募截止时间', { exact: false }).fill(local)
      await author.getByRole('checkbox').check()
      const pending = author.waitForResponse(
        (r) =>
          r.request().method() === 'POST' &&
          new URL(r.url()).pathname === `/api/v1/competitions/${scopeId}/teams`,
      )
      await author.getByRole('button', { name: '创建私有团队', exact: true }).click()
      const response = await pending
      expect(response.status()).toBe(200)
      const id = (await response.json()).data.id as string
      await author.getByRole('link', { name: '查看我的团队', exact: true }).click()
      await expect(author).toHaveURL(new RegExp(`/account/teams/${id}$`))
      return id
    }
    const first = await createTeam()
    await expect(author.getByText('1/3人（含队长）', { exact: false })).toBeVisible()
    expect((await publicPage.request.get(`/api/v1/me/teams/${first}`)).status()).toBe(401)
    await reviewer.page.goto(`/account/teams/${first}`)
    await expect(reviewer.page.getByRole('heading', { name: '未找到可访问的资料' })).toBeVisible()
    await expect(reviewer.page.getByText(teamName, { exact: true })).toHaveCount(0)
    await author.screenshot({
      path: 'test-results/private-team-active-desktop.png',
      fullPage: true,
      animations: 'disabled',
    })
    expect(
      await author.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth),
    ).toBe(true)
    await author.getByLabel('解散原因', { exact: false }).fill('自动化解散验证，保留历史。')
    await author.getByRole('checkbox', { name: '确认解散并释放有效成员资格' }).check()
    await author.getByRole('checkbox', { name: '我了解此操作不能撤销，且不代表官方退赛' }).check()
    const pending = author.waitForResponse(
      (r) =>
        r.request().method() === 'POST' &&
        new URL(r.url()).pathname === `/api/v1/me/teams/${first}/dissolve`,
    )
    await author.getByRole('button', { name: '解散团队', exact: true }).click()
    expect((await pending).status()).toBe(200)
    await expect(author.getByRole('heading', { name: '解散记录' })).toBeVisible()
    await expect(author.getByRole('button', { name: '解散团队', exact: true })).toHaveCount(0)
    await author.goto(`/competitions/${scopeId}/create-team`)
    const second = await createTeam()
    expect(second).not.toBe(first)
    await openTeamMenu(author, '招募与成员')
    await author.getByRole('link', { name: '私有草稿', exact: true }).click()
    await expect(author.getByRole('heading', { name: '编辑私有招募草稿' })).toBeVisible()
    await author.getByLabel('合作方式', { exact: true }).selectOption('ONLINE')
    await author.getByRole('button', { name: '添加岗位', exact: true }).click()
    const firstPosition = author.locator('.position-editor').first()
    await firstPosition.getByLabel('岗位名称', { exact: true }).fill('开发与协调')
    await firstPosition.getByLabel('岗位目标人数', { exact: false }).fill('1')
    await firstPosition.getByRole('radio').check()
    await firstPosition.getByRole('button', { name: '添加技能要求', exact: true }).click()
    await firstPosition
      .getByLabel('技能', { exact: true })
      .selectOption({ label: 'Java（科技创新）' })
    await firstPosition.getByLabel('最低等级', { exact: false }).fill('3')
    await firstPosition.getByLabel('重要度', { exact: false }).fill('2')
    await firstPosition.getByRole('checkbox', { name: '作为岗位硬要求' }).check()
    await author.getByRole('button', { name: '添加岗位', exact: true }).click()
    const secondPosition = author.locator('.position-editor').nth(1)
    await secondPosition.getByLabel('岗位名称', { exact: true }).fill('设计协作')
    await secondPosition.getByLabel('岗位目标人数', { exact: false }).fill('2')
    const acknowledgment = author.getByRole('checkbox', {
      name: '我已核对资格、岗位人数和队长主岗位，参赛资格仍须向主办方确认',
    })
    await acknowledgment.check()
    const saving = author.waitForResponse(
      (r) =>
        r.request().method() === 'PUT' &&
        new URL(r.url()).pathname === `/api/v1/me/teams/${second}/recruitment-draft`,
    )
    await author.getByRole('button', { name: '保存私有招募草稿', exact: true }).click()
    const savedResponse = await saving
    expect(savedResponse.status()).toBe(200)
    const submittedBody = savedResponse.request().postDataJSON()
    await expect(
      author.getByText('私有招募草稿已保存，公开内容以审核状态为准。', { exact: true }),
    ).toBeVisible()
    await expect(acknowledgment).not.toBeChecked()
    const savedDraft = (
      await (await author.request.get(`/api/v1/me/teams/${second}/recruitment-draft`)).json()
    ).data
    expect(savedDraft.positions).toHaveLength(2)
    const originalPositionId = savedDraft.positions.find(
      (p: { code: string }) => p.code === submittedBody.captainPositionCode,
    ).id
    const external = await author.request.put(`/api/v1/me/teams/${second}/recruitment-draft`, {
      headers: { [csrf.headerName]: csrf.token, 'Idempotency-Key': randomUUID() },
      data: {
        ...submittedBody,
        expectedVersion: savedDraft.team.version,
        content: { ...submittedBody.content, goal: '另一个窗口的修改（自动化演示）' },
      },
    })
    expect(external.status()).toBe(200)
    await author.getByLabel('合作目标', { exact: true }).fill('保留本地修改，验证版本冲突')
    await acknowledgment.check()
    const conflicting = author.waitForResponse(
      (r) =>
        r.request().method() === 'PUT' &&
        new URL(r.url()).pathname === `/api/v1/me/teams/${second}/recruitment-draft`,
    )
    await author.getByRole('button', { name: '保存私有招募草稿', exact: true }).click()
    expect((await conflicting).status()).toBe(409)
    await expect(author.getByLabel('合作目标', { exact: true })).toHaveValue(
      '保留本地修改，验证版本冲突',
    )
    await author.getByRole('button', { name: '重新读取草稿', exact: true }).click()
    await author.getByRole('button', { name: '确认丢弃并重新读取', exact: true }).click()
    await expect(author.getByLabel('合作目标', { exact: true })).toHaveValue(
      '另一个窗口的修改（自动化演示）',
    )
    await expect(acknowledgment).not.toBeChecked()
    const latestDraft = (
      await (await author.request.get(`/api/v1/me/teams/${second}/recruitment-draft`)).json()
    ).data
    expect(
      latestDraft.positions.find(
        (p: { code: string }) => p.code === submittedBody.captainPositionCode,
      ).id,
    ).toBe(originalPositionId)
    await author.screenshot({
      path: 'test-results/private-recruitment-editor-desktop.png',
      fullPage: true,
      animations: 'disabled',
    })
    await author.setViewportSize({ width: 1280, height: 900 })
    expect(
      await author.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth),
    ).toBe(true)
    await author.setViewportSize({ width: 1440, height: 1000 })
    await reviewer.page.goto(`/account/teams/${second}/recruitment`)
    await expect(reviewer.page.getByRole('heading', { name: '未找到可访问的资料' })).toBeVisible()
    await expect(reviewer.page.locator('form')).toHaveCount(0)
    await openTeamMenu(author, '核对赛事来源、岗位变动和已有提交')
    await author.getByRole('link', { name: '查看招募提交记录', exact: true }).click()
    await expect(author.getByRole('heading', { name: '招募提交记录', exact: true })).toBeVisible()
    const submitConsent = author.getByRole('checkbox', {
      name: '我已核对已保存草稿及参赛资格，确认提交待处理',
    })
    await expect(submitConsent).not.toBeChecked()
    await submitConsent.check()
    const submitting = author.waitForResponse(
      (r) =>
        r.request().method() === 'POST' &&
        new URL(r.url()).pathname === `/api/v1/me/teams/${second}/recruitment-submissions`,
    )
    await author.getByRole('button', { name: '提交招募待处理', exact: true }).click()
    const submitResponse = await submitting
    expect(submitResponse.status()).toBe(200)
    const submissionId = (await submitResponse.json()).data.id
    await expect(author.getByText('招募已提交待处理，仍未公开。', { exact: true })).toBeVisible()
    await expect(author.getByRole('button', { name: '提交招募待处理', exact: true })).toHaveCount(0)
    await author.screenshot({
      path: 'test-results/recruitment-submission-pending-desktop.png',
      fullPage: true,
      animations: 'disabled',
    })
    await author.getByRole('link', { name: '查看与编辑私有招募草稿', exact: true }).click()
    await expect(
      author.getByText('招募已提交待处理，草稿已冻结。撤回后才能继续编辑。', { exact: true }),
    ).toBeVisible()
    await expect(author.getByLabel('合作目标', { exact: true })).toBeDisabled()
    await expect(
      author.getByRole('button', { name: '保存私有招募草稿', exact: true }),
    ).toBeDisabled()
    await openTeamMenu(author, '核对赛事来源、岗位变动和已有提交')
    await author.getByRole('link', { name: '查看招募提交记录', exact: true }).click()
    await author
      .getByRole('link', { name: `查看提交 #${submissionId} 的历史快照`, exact: true })
      .click()
    await expect(
      author.getByRole('heading', { name: `招募提交快照 #${submissionId}`, exact: true }),
    ).toBeVisible()
    await expect(author.getByText('另一个窗口的修改（自动化演示）', { exact: true })).toBeVisible()
    await expect(
      author.getByRole('heading', { name: '开发与协调 · 1 人 · 队长主岗位', exact: true }),
    ).toBeVisible()
    await expect(
      author.getByText('Java（科技创新） · 等级 3 · 重要度 2 · 硬性要求', { exact: true }),
    ).toBeVisible()
    await author.screenshot({
      path: 'test-results/recruitment-submission-snapshot-desktop.png',
      fullPage: true,
      animations: 'disabled',
    })
    await author.setViewportSize({ width: 1280, height: 900 })
    expect(
      await author.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth),
    ).toBe(true)
    await author.setViewportSize({ width: 1440, height: 1000 })
    expect(
      (
        await publicPage.request.get(
          `/api/v1/me/teams/${second}/recruitment-submissions/${submissionId}`,
        )
      ).status(),
    ).toBe(401)
    await reviewer.page.goto(`/account/teams/${second}/submissions/${submissionId}`)
    await expect(reviewer.page.getByRole('heading', { name: '未找到可访问的资料' })).toBeVisible()
    await expect(
      reviewer.page.getByText('另一个窗口的修改（自动化演示）', { exact: true }),
    ).toHaveCount(0)
    await reviewer.page.goto(`/admin/team-recruitment-submissions/${submissionId}`)
    await expect(reviewer.page.getByRole('heading', { name: '未找到可访问的资料' })).toBeVisible()
    const management = reviewer.page.getByRole('navigation', { name: '主导航' })
    await management.locator('summary').filter({ hasText: '审核管理' }).click()
    await management.getByRole('link', { name: '审核工作台', exact: true }).click()
    await reviewer.page.getByRole('link', { name: '招募审核', exact: true }).click()
    await expect(
      reviewer.page.getByRole('heading', { name: '招募审核任务', exact: true }),
    ).toBeVisible()
    const recruitmentRow = reviewer.page.getByRole('row').filter({ hasText: teamName })
    await expect(recruitmentRow).toHaveCount(1)
    await reviewer.page.screenshot({
      path: 'test-results/recruitment-review-queue-desktop.png',
      fullPage: true,
      animations: 'disabled',
    })
    await reviewer.page.setViewportSize({ width: 1280, height: 900 })
    expect(
      await reviewer.page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth),
    ).toBe(true)
    await reviewer.page.setViewportSize({ width: 1440, height: 1000 })
    const claimingRecruitment = reviewer.page.waitForResponse(
      (r) =>
        r.request().method() === 'POST' &&
        new URL(r.url()).pathname ===
          `/api/v1/admin/team-recruitment-submissions/${submissionId}/claim`,
    )
    await recruitmentRow.getByRole('button', { name: '领取并查阅', exact: true }).click()
    const recruitmentClaim = await claimingRecruitment
    expect(recruitmentClaim.status()).toBe(200)
    expect(recruitmentClaim.request().postDataJSON()).toEqual({ expectedVersion: 1 })
    await expect(
      reviewer.page.getByRole('heading', {
        name: `已领取的招募快照 #${submissionId}`,
        exact: true,
      }),
    ).toBeVisible()
    await expect(
      reviewer.page.getByText('另一个窗口的修改（自动化演示）', { exact: true }),
    ).toBeVisible()
    await expect(
      reviewer.page.getByText('Java（科技创新） · 等级 3 · 重要度 2 · 硬性要求', { exact: true }),
    ).toBeVisible()
    await expect(reviewer.page.locator('#recruitment-approve-form')).toHaveCount(1)
    await expect(reviewer.page.locator('#recruitment-reject-form')).toHaveCount(1)
    const inspecting = reviewer.page.waitForResponse(
      (r) =>
        r.request().method() === 'GET' &&
        new URL(r.url()).pathname ===
          `/api/v1/admin/team-recruitment-submissions/${submissionId}/readiness`,
    )
    await reviewer.page.getByRole('button', { name: '检查当前自动条件', exact: true }).click()
    const inspected = await inspecting
    expect(inspected.status()).toBe(200)
    const readiness = (await inspected.json()).data
    expect(readiness.automaticChecksPassed).toBe(true)
    expect(readiness.manualChecksRequired).toBe(true)
    expect(readiness.issues).toEqual([])
    await expect(
      reviewer.page.getByRole('heading', { name: '本次自动检查未发现问题', exact: true }),
    ).toBeVisible()
    await expect(
      reviewer.page.getByRole('checkbox', { name: '确认驳回本次招募并通知队长' }),
    ).not.toBeChecked()
    await reviewer.page.screenshot({
      path: 'test-results/recruitment-readiness-panel-desktop.png',
      fullPage: true,
      animations: 'disabled',
    })
    await expect(
      reviewer.page.getByRole('checkbox', { name: '确认驳回本次招募并通知队长' }),
    ).not.toBeChecked()
    await expect(
      reviewer.page.getByRole('button', { name: '通过审核并公开', exact: true }),
    ).toHaveCount(0)
    await reviewer.page.screenshot({
      path: 'test-results/recruitment-review-snapshot-desktop.png',
      fullPage: true,
      animations: 'disabled',
    })
    await reviewer.page.setViewportSize({ width: 1280, height: 900 })
    expect(
      await reviewer.page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth),
    ).toBe(true)
    await reviewer.page.setViewportSize({ width: 1440, height: 1000 })
    expect(
      (
        await author.request.get(`/api/v1/admin/team-recruitment-submissions/${submissionId}`)
      ).status(),
    ).toBe(403)
    const otherReviewer = await reviewerPage(browser, 'appeal')
    try {
      await otherReviewer.page.goto(`/admin/team-recruitment-submissions/${submissionId}`)
      await expect(
        otherReviewer.page.getByRole('heading', { name: '未找到可访问的资料' }),
      ).toBeVisible()
      await expect(
        otherReviewer.page.getByText('另一个窗口的修改（自动化演示）', { exact: true }),
      ).toHaveCount(0)
      await otherReviewer.page.goto('/admin/team-recruitment-submissions')
      await expect(
        otherReviewer.page.getByRole('heading', { name: '招募审核任务', exact: true }),
      ).toBeVisible()
      await expect(otherReviewer.page.getByRole('row').filter({ hasText: teamName })).toHaveCount(0)
    } finally {
      await closeReviewer(otherReviewer.context)
    }
    await author.getByRole('link', { name: '招募提交记录', exact: true }).click()
    await author.getByLabel('撤回原因', { exact: false }).fill('浏览器测试：补充资料后再提交。')
    await author.getByRole('checkbox', { name: '确认撤回本次待处理招募' }).check()
    const withdrawing = author.waitForResponse(
      (r) =>
        r.request().method() === 'POST' &&
        new URL(r.url()).pathname ===
          `/api/v1/me/teams/${second}/recruitment-submissions/${submissionId}/withdraw`,
    )
    await author.getByRole('button', { name: '撤回招募', exact: true }).click()
    expect((await withdrawing).status()).toBe(200)
    await expect(author.getByText('招募已撤回，历史快照保留。', { exact: true })).toBeVisible()
    await reviewer.page.getByRole('button', { name: '检查当前自动条件', exact: true }).click()
    await expect(reviewer.page.getByRole('heading', { name: '未找到可访问的资料' })).toBeVisible()
    await expect(
      reviewer.page.getByText('另一个窗口的修改（自动化演示）', { exact: true }),
    ).toHaveCount(0)
    await reviewer.page.getByRole('link', { name: '招募审核任务', exact: true }).click()
    await expect(
      reviewer.page.getByRole('heading', { name: '招募审核任务', exact: true }),
    ).toBeVisible()
    await expect(reviewer.page.getByRole('row').filter({ hasText: teamName })).toHaveCount(0)
    await expect(submitConsent).not.toBeChecked()
    await author.getByRole('link', { name: '查看与编辑私有招募草稿', exact: true }).click()
    await expect(author.getByLabel('合作目标', { exact: true })).toBeEnabled()
    await author.getByLabel('合作目标', { exact: true }).fill('撤回后修改的草稿（自动化演示）')
    await acknowledgment.check()
    const savingAgain = author.waitForResponse(
      (r) =>
        r.request().method() === 'PUT' &&
        new URL(r.url()).pathname === `/api/v1/me/teams/${second}/recruitment-draft`,
    )
    await author.getByRole('button', { name: '保存私有招募草稿', exact: true }).click()
    expect((await savingAgain).status()).toBe(200)
    await expect(
      author.getByText('私有招募草稿已保存，公开内容以审核状态为准。', { exact: true }),
    ).toBeVisible()
    await openTeamMenu(author, '核对赛事来源、岗位变动和已有提交')
    await author.getByRole('link', { name: '查看招募提交记录', exact: true }).click()
    await author
      .getByRole('link', { name: `查看提交 #${submissionId} 的历史快照`, exact: true })
      .click()
    await expect(author.getByText('另一个窗口的修改（自动化演示）', { exact: true })).toBeVisible()
    await expect(author.getByText('撤回后修改的草稿（自动化演示）', { exact: true })).toHaveCount(0)
    await expect(author.getByText('浏览器测试：补充资料后再提交。', { exact: true })).toBeVisible()
    async function submitRecruitmentAgain() {
      await author
        .getByRole('checkbox', { name: '我已核对已保存草稿及参赛资格，确认提交待处理' })
        .check()
      const response = author.waitForResponse(
        (r) =>
          r.request().method() === 'POST' &&
          new URL(r.url()).pathname === `/api/v1/me/teams/${second}/recruitment-submissions`,
      )
      await author.getByRole('button', { name: '提交招募待处理', exact: true }).click()
      const result = await response
      expect(result.status()).toBe(200)
      await expect(author.getByText('招募已提交待处理，仍未公开。', { exact: true })).toBeVisible()
      return (await result.json()).data.id as string
    }
    await author.getByRole('link', { name: '招募提交记录', exact: true }).click()
    const rejectedId = await submitRecruitmentAgain()
    await reviewer.page.goto('/admin/team-recruitment-submissions')
    const rejectionRow = reviewer.page.getByRole('row').filter({ hasText: teamName })
    await expect(rejectionRow).toHaveCount(1)
    await rejectionRow.getByRole('button', { name: '领取并查阅', exact: true }).click()
    await expect(
      reviewer.page.getByRole('heading', { name: `已领取的招募快照 #${rejectedId}`, exact: true }),
    ).toBeVisible()
    const rejectReason = '浏览器驳回演示：请明确合作目标，不代表真实运营核验。'
    await reviewer.page.getByLabel('驳回理由', { exact: false }).fill(rejectReason)
    const rejectConfirm = reviewer.page.getByRole('checkbox', {
      name: '确认驳回本次招募并通知队长',
    })
    await expect(rejectConfirm).not.toBeChecked()
    await expect(
      reviewer.page.getByRole('button', { name: '驳回招募', exact: true }),
    ).toBeDisabled()
    await reviewer.page.screenshot({
      path: 'test-results/recruitment-rejection-form-desktop.png',
      fullPage: true,
      animations: 'disabled',
    })
    await reviewer.page.setViewportSize({ width: 1280, height: 900 })
    expect(
      await reviewer.page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth),
    ).toBe(true)
    await reviewer.page.setViewportSize({ width: 1440, height: 1000 })
    await rejectConfirm.check()
    const rejecting = reviewer.page.waitForResponse(
      (r) =>
        r.request().method() === 'POST' &&
        new URL(r.url()).pathname ===
          `/api/v1/admin/team-recruitment-submissions/${rejectedId}/reject`,
    )
    await reviewer.page.getByRole('button', { name: '驳回招募', exact: true }).click()
    expect((await rejecting).status()).toBe(200)
    await expect(
      reviewer.page.getByRole('heading', { name: '驳回已保存', exact: true }),
    ).toBeVisible()
    await expect(reviewer.page.locator('.recruitment-snapshot')).toHaveCount(0)
    await reviewer.page.screenshot({
      path: 'test-results/recruitment-rejection-receipt-desktop.png',
      fullPage: true,
      animations: 'disabled',
    })
    await author.goto('/notifications')
    const rejectionNotice = author
      .locator('.notification-list li')
      .filter({ hasText: '招募审核未通过' })
    await expect(rejectionNotice).toHaveCount(1)
    await rejectionNotice.getByRole('link', { name: '查看相关事项', exact: true }).click()
    await expect(author).toHaveURL(
      new RegExp(`/account/teams/${second}/submissions/${rejectedId}$`),
    )
    await expect(author.getByText(rejectReason, { exact: true })).toBeVisible()
    await author.getByRole('link', { name: '招募提交记录', exact: true }).click()
    await author.getByRole('link', { name: '查看与编辑私有招募草稿', exact: true }).click()
    await expect(author.getByLabel('合作目标', { exact: true })).toBeEnabled()
    await author.getByLabel('合作目标', { exact: true }).fill('驳回后补充的目标（自动化演示）')
    await acknowledgment.check()
    const savingRejected = author.waitForResponse(
      (r) =>
        r.request().method() === 'PUT' &&
        new URL(r.url()).pathname === `/api/v1/me/teams/${second}/recruitment-draft`,
    )
    await author.getByRole('button', { name: '保存私有招募草稿', exact: true }).click()
    expect((await savingRejected).status()).toBe(200)
    await expect(
      author.getByText('私有招募草稿已保存，公开内容以审核状态为准。', { exact: true }),
    ).toBeVisible()
    await openTeamMenu(author, '核对赛事来源、岗位变动和已有提交')
    await author.getByRole('link', { name: '查看招募提交记录', exact: true }).click()
    const resubmittedId = await submitRecruitmentAgain()
    expect(resubmittedId).not.toBe(rejectedId)
    await author
      .getByRole('link', { name: `查看提交 #${rejectedId} 的历史快照`, exact: true })
      .click()
    await expect(author.getByText(rejectReason, { exact: true })).toBeVisible()
    await expect(author.getByText('撤回后修改的草稿（自动化演示）', { exact: true })).toBeVisible()
    await expect(author.getByText('驳回后补充的目标（自动化演示）', { exact: true })).toHaveCount(0)
    await author.screenshot({
      path: 'test-results/recruitment-rejection-history-desktop.png',
      fullPage: true,
      animations: 'disabled',
    })
    await reviewer.page.goto('/admin/team-recruitment-submissions')
    const approvalRow = reviewer.page.getByRole('row').filter({ hasText: teamName })
    await approvalRow.getByRole('button', { name: '领取并查阅', exact: true }).click()
    await expect(reviewer.page).toHaveURL(
      new RegExp(`/admin/team-recruitment-submissions/${resubmittedId}$`),
    )
    const approvalForm = reviewer.page.locator('#recruitment-approve-form')
    const approvalButton = approvalForm.getByRole('button', { name: '保存审核通过', exact: true })
    const approvalBoxes = approvalForm.getByRole('checkbox')
    await expect(approvalBoxes).toHaveCount(4)
    await expect(approvalButton).toBeDisabled()
    for (const box of await approvalBoxes.all()) await expect(box).not.toBeChecked()
    await reviewer.page.getByRole('button', { name: '检查当前自动条件', exact: true }).click()
    await expect(
      reviewer.page.getByRole('heading', { name: '本次自动检查未发现问题', exact: true }),
    ).toBeVisible()
    for (const box of await approvalBoxes.all()) await expect(box).not.toBeChecked()
    const approvalReason = '浏览器批准演示：仅测试流程，不是真实来源或资格核验。'
    await approvalForm.getByLabel('审核通过说明', { exact: false }).fill(approvalReason)
    for (const box of await approvalBoxes.all()) {
      await expect(approvalButton).toBeDisabled()
      await box.check()
    }
    await expect(approvalButton).toBeEnabled()
    await reviewer.page.setViewportSize({ width: 1280, height: 900 })
    expect(
      await reviewer.page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth),
    ).toBe(true)
    await approvalForm.screenshot({
      path: 'test-results/recruitment-approval-form-1280.png',
      animations: 'disabled',
    })
    await reviewer.page.setViewportSize({ width: 1440, height: 1000 })
    await approvalForm.getByLabel('审核通过说明', { exact: false }).press('Tab')
    await expect(approvalButton).toBeFocused()
    await approvalForm.screenshot({
      path: 'test-results/recruitment-approval-form-desktop.png',
      animations: 'disabled',
    })
    const approving = reviewer.page.waitForResponse(
      (r) =>
        r.request().method() === 'POST' &&
        new URL(r.url()).pathname ===
          `/api/v1/admin/team-recruitment-submissions/${resubmittedId}/approve`,
    )
    await approvalButton.click()
    const approvalResponse = await approving
    expect(approvalResponse.status()).toBe(200)
    expect(approvalResponse.request().postDataJSON()).toEqual({
      expectedVersion: 2,
      reason: approvalReason,
      checks: {
        sourceChecked: true,
        eligibilityChecked: true,
        positionsChecked: true,
        contentSafetyChecked: true,
      },
    })
    await expect(
      reviewer.page.getByRole('heading', { name: '审核通过已保存', exact: true }),
    ).toBeVisible()
    await expect(
      reviewer.page.getByText('审核通过已保存，公开展示受实时条件限制。', { exact: true }),
    ).toBeVisible()
    await expect(reviewer.page.locator('form')).toHaveCount(0)
    await expect(reviewer.page.locator('.recruitment-snapshot')).toHaveCount(0)
    await reviewer.page.screenshot({
      path: 'test-results/recruitment-approval-receipt-desktop.png',
      fullPage: true,
      animations: 'disabled',
    })
    await author.goto('/notifications')
    const approvalNotice = author
      .locator('.notification-list li')
      .filter({ hasText: '招募审核通过已保存' })
    await expect(approvalNotice).toHaveCount(1)
    await approvalNotice.getByRole('link', { name: '查看相关事项', exact: true }).click()
    await expect(author).toHaveURL(
      new RegExp(`/account/teams/${second}/submissions/${resubmittedId}$`),
    )
    await expect(author.getByText(approvalReason, { exact: true })).toBeVisible()
    await expect(author.locator('.recruitment-snapshot')).toContainText('审核通过')
    await expect(author.locator('.recruitment-snapshot')).toContainText('当前可见性以实时条件为准')
    await author.screenshot({
      path: 'test-results/recruitment-approval-owner-history-desktop.png',
      fullPage: true,
      animations: 'disabled',
    })
    const approvedTeam = await author.request.get(`/api/v1/me/teams/${second}`)
    expect(approvedTeam.status()).toBe(200)
    const approvedData = (await approvedTeam.json()).data
    expect(approvedData).toMatchObject({
      reviewStatus: 'APPROVED',
      memberCount: 1,
    })
    const publicRecruitment = await publicPage.request.get(`/api/v1/teams/${second}`)
    expect(publicRecruitment.status()).toBe(200)
    const publicBody = (await publicRecruitment.json()).data
    expect(publicBody.team).toMatchObject({ id: second, memberCount: 1, name: teamName })
    expect(publicBody).not.toHaveProperty('closeReason')
    expect(publicBody.team).not.toHaveProperty('captainId')
    const publicTeams = await publicPage.request.get(`/api/v1/competitions/${scopeId}/teams`)
    expect(publicTeams.status()).toBe(200)
    expect(
      (await publicTeams.json()).data.items.some((item: { id: string }) => item.id === second),
    ).toBe(true)
    await publicPage.goto(`/competitions/${scopeId}`)
    await publicPage.getByRole('link', { name: '查看队伍招募', exact: true }).click()
    await expect(publicPage).toHaveURL(new RegExp(`/competitions/${scopeId}/teams$`))
    await expect(publicPage.getByRole('heading', { name: '队伍招募', exact: true })).toBeVisible()
    const publicRecruitmentLink = publicPage.getByRole('link', { name: teamName, exact: true })
    await expect(publicRecruitmentLink).toBeVisible()
    await expect(
      publicPage.getByText('站内有效成员 1/3 人（含队长）', { exact: true }),
    ).toBeVisible()
    await publicPage.setViewportSize({ width: 1280, height: 900 })
    expect(
      await publicPage.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth),
    ).toBe(true)
    await publicPage.screenshot({
      path: 'test-results/public-recruitment-list-1280.png',
      fullPage: true,
      animations: 'disabled',
    })
    await publicPage.setViewportSize({ width: 1440, height: 1000 })
    await publicPage.screenshot({
      path: 'test-results/public-recruitment-list-desktop.png',
      fullPage: true,
      animations: 'disabled',
    })

    // Search uses the actual public API and approved snapshot; no mocked result cards.
    await publicPage.getByLabel('关键词（最多100字符）', { exact: true }).fill(teamName)
    await publicPage.getByLabel('合作方式', { exact: true }).selectOption('ONLINE')
    await publicPage.getByLabel('排序', { exact: true }).selectOption('DEADLINE_ASC')
    const searching = publicPage.waitForResponse(
      (r) =>
        r.request().method() === 'GET' &&
        new URL(r.url()).pathname === '/api/v1/competitions/' + scopeId + '/teams' &&
        new URL(r.url()).searchParams.get('q') === teamName,
    )
    await publicPage.getByRole('button', { name: '搜索招募', exact: true }).click()
    const searchResponse = await searching
    expect(searchResponse.status()).toBe(200)
    expect((await searchResponse.json()).data.total).toBe(1)
    expect(new URL(publicPage.url()).searchParams.get('sort')).toBe('DEADLINE_ASC')
    await expect(publicRecruitmentLink).toBeVisible()
    for (const width of [1280, 1440]) {
      await publicPage.setViewportSize({ width, height: 1000 })
      expect(
        await publicPage.evaluate(() => document.documentElement.scrollWidth <= innerWidth),
      ).toBe(true)
      await publicPage.screenshot({
        path: 'test-results/recruitment-search-' + width + '.png',
        fullPage: true,
      })
    }
    await publicPage.reload()
    await expect(publicPage.getByLabel('关键词（最多100字符）', { exact: true })).toHaveValue(
      teamName,
    )
    await expect(publicRecruitmentLink).toBeVisible()
    await publicPage.getByLabel('合作方式', { exact: true }).selectOption('OFFLINE')
    await publicPage.getByRole('button', { name: '搜索招募', exact: true }).click()
    await expect(
      publicPage.getByRole('heading', { name: '没有符合条件的招募', exact: true }),
    ).toBeVisible()
    await publicPage.screenshot({
      path: 'test-results/recruitment-search-empty.png',
      fullPage: true,
    })
    await publicPage.goBack()
    await expect(publicPage.getByLabel('合作方式', { exact: true })).toHaveValue('ONLINE')
    await expect(publicRecruitmentLink).toBeVisible()
    await publicPage.getByRole('button', { name: '重置条件', exact: true }).click()
    await expect(publicRecruitmentLink).toBeVisible()
    expect(new URL(publicPage.url()).search).toBe('')
    await publicRecruitmentLink.focus()
    const javaSkillId = publicBody.positions
      .flatMap((p: { skills: { skillId: string; name: string }[] }) => p.skills)
      .find((s: { name: string }) => s.name === 'Java')?.skillId
    expect(javaSkillId).toBeTruthy()
    const categorySourceResponse = await publicPage.request.get(`/api/v1/competitions/${scopeId}`)
    expect(categorySourceResponse.status()).toBe(200)
    const sourceCategory = (await categorySourceResponse.json()).data.content.categoryCode
    const categoryDictionaryResponse = await publicPage.request.get(
      '/api/v1/competition-categories',
    )
    expect(categoryDictionaryResponse.status()).toBe(200)
    const otherCategory = (await categoryDictionaryResponse.json()).data.find(
      (c: { code: string }) => c.code !== sourceCategory,
    )?.code
    expect(otherCategory).toBeTruthy()
    // Both routes search approved position titles and public skill labels through the real API.
    await publicPage.getByLabel('赛事分类', { exact: true }).selectOption(sourceCategory)
    await publicPage.getByLabel('技能需求标签', { exact: true }).selectOption(javaSkillId)
    await publicPage.getByLabel('岗位名称（最多100字符）', { exact: true }).fill('开发')
    await publicPage.getByRole('button', { name: '搜索招募', exact: true }).click()
    await expect(publicRecruitmentLink).toBeVisible()
    expect(new URL(publicPage.url()).searchParams.get('positionQ')).toBe('开发')
    expect(new URL(publicPage.url()).searchParams.get('skillId')).toBe(javaSkillId)
    // Captain fills DEV; another position's vacancy must not satisfy DEV + Java.
    await publicPage.getByLabel('仅看有空缺岗位', { exact: true }).check()
    await publicPage.getByRole('button', { name: '搜索招募', exact: true }).click()
    await expect(publicPage.getByRole('heading', { name: '没有符合条件的招募' })).toBeVisible()
    expect(new URL(publicPage.url()).searchParams.get('vacancyOnly')).toBe('true')
    await publicPage.getByLabel('仅看有空缺岗位', { exact: true }).uncheck()
    await publicPage.getByRole('button', { name: '搜索招募', exact: true }).click()
    await expect(publicRecruitmentLink).toBeVisible()
    // Nationwide discovery reads the same real approved team, without replacing the scoped flow.
    await publicPage
      .getByRole('navigation', { name: '主导航' })
      .locator('summary')
      .filter({ hasText: '组队协作' })
      .click()
    await publicPage
      .getByRole('navigation', { name: '主导航' })
      .getByRole('link', { name: '寻找队伍', exact: true })
      .click()
    await expect(publicPage.getByRole('heading', { name: '寻找队伍', exact: true })).toBeVisible()
    await publicPage.getByLabel('关键词（最多100字符）', { exact: true }).fill(teamName)
    await publicPage.getByLabel('合作方式', { exact: true }).selectOption('ONLINE')
    await publicPage.getByLabel('排序', { exact: true }).selectOption('DEADLINE_ASC')
    const nationwideSearch = publicPage.waitForResponse(
      (r) =>
        r.request().method() === 'GET' &&
        new URL(r.url()).pathname === '/api/v1/teams' &&
        new URL(r.url()).searchParams.get('q') === teamName,
    )
    await publicPage.getByLabel('岗位名称（最多100字符）', { exact: true }).fill('开发')
    await publicPage.getByLabel('赛事分类', { exact: true }).selectOption(sourceCategory)
    await publicPage.getByLabel('技能需求标签', { exact: true }).selectOption(javaSkillId)
    await publicPage.getByRole('button', { name: '搜索招募', exact: true }).click()
    const nationwideResponse = await nationwideSearch
    expect(nationwideResponse.status()).toBe(200)
    expect((await nationwideResponse.json()).data.total).toBe(1)
    expect(new URL(publicPage.url()).searchParams.get('positionQ')).toBe('开发')
    await expect(publicRecruitmentLink).toBeVisible()
    const sourceLink = publicPage.getByRole('link', {
      name: `查看${teamName}的关联赛事`,
      exact: true,
    })
    await expect(sourceLink).toHaveAttribute('href', `/competitions/${scopeId}`)
    await publicPage.getByLabel('岗位名称（最多100字符）', { exact: true }).fill('')
    await publicPage.getByLabel('技能需求标签', { exact: true }).selectOption('')
    await publicPage.getByLabel('仅看有空缺岗位', { exact: true }).check()
    await publicPage.getByRole('button', { name: '搜索招募', exact: true }).click()
    await expect(publicRecruitmentLink).toBeVisible()
    await publicPage.reload()
    await expect(publicPage.getByLabel('仅看有空缺岗位', { exact: true })).toBeChecked()
    await expect(publicPage.getByLabel('赛事分类', { exact: true })).toHaveValue(sourceCategory)
    expect(new URL(publicPage.url()).searchParams.get('categoryCode')).toBe(sourceCategory)
    await publicPage.getByLabel('赛事分类', { exact: true }).selectOption(otherCategory)
    await publicPage.getByRole('button', { name: '搜索招募', exact: true }).click()
    await expect(publicPage.getByRole('heading', { name: '没有符合条件的招募' })).toBeVisible()
    await publicPage.screenshot({ path: 'test-results/category-search-empty.png', fullPage: true })
    await publicPage.getByLabel('赛事分类', { exact: true }).selectOption(sourceCategory)
    await publicPage.getByRole('button', { name: '搜索招募', exact: true }).click()
    await expect(publicRecruitmentLink).toBeVisible()
    for (const width of [1280, 1440]) {
      await publicPage.setViewportSize({ width, height: 1000 })
      expect(
        await publicPage.evaluate(() => document.documentElement.scrollWidth <= innerWidth),
      ).toBe(true)
      await publicPage.screenshot({
        path: `test-results/category-search-${width}.png`,
        fullPage: true,
      })
    }
    await publicPage.reload()
    await expect(publicRecruitmentLink).toBeVisible()
    await expect(publicPage.getByLabel('排序', { exact: true })).toHaveValue('DEADLINE_ASC')
    await publicPage
      .getByLabel('关键词（最多100字符）', { exact: true })
      .fill(`无结果合成关键词-${randomUUID()}`)
    await publicPage.getByRole('button', { name: '搜索招募', exact: true }).click()
    await expect(
      publicPage.getByRole('heading', { name: '没有符合条件的招募', exact: true }),
    ).toBeVisible()
    await publicPage.screenshot({
      path: 'test-results/nationwide-recruitment-empty.png',
      fullPage: true,
    })
    await publicPage.goBack()
    await expect(publicRecruitmentLink).toBeVisible()
    const nationwidePageTwo = new URL(publicPage.url())
    nationwidePageTwo.searchParams.set('page', '2')
    await publicPage.goto(nationwidePageTwo.toString())
    await expect(
      publicPage.getByRole('heading', { name: '这一页暂无招募', exact: true }),
    ).toBeVisible()
    await expect(publicPage.getByText('第2页 · 共1条', { exact: true })).toBeVisible()
    await publicPage.getByRole('link', { name: '返回第一页', exact: true }).click()
    await expect(publicRecruitmentLink).toBeVisible()
    await sourceLink.focus()
    await sourceLink.press('Enter')
    await expect(publicPage).toHaveURL(new RegExp(`/competitions/${scopeId}$`))
    await publicPage.goBack()
    await expect(publicRecruitmentLink).toBeVisible()
    await publicPage.getByRole('button', { name: '重置条件', exact: true }).click()
    await expect(publicPage).toHaveURL(/\/teams$/)
    await publicRecruitmentLink.focus()
    await expect(publicRecruitmentLink).toBeFocused()
    await publicRecruitmentLink.press('Enter')
    await expect(publicPage).toHaveURL(new RegExp(`/teams/${second}$`))
    const publicContent = publicPage.locator('.public-recruitment-content')
    await expect(publicContent).toContainText('驳回后补充的目标（自动化演示）')
    await expect(publicContent).toContainText('Java · 要求等级 3/5')
    await expect(publicContent).toContainText('申请须经队长批准才建立站内成员关系')
    await expect(publicContent).not.toContainText(approvalReason)
    await expect(publicPage.locator('form')).toHaveCount(0)
    await expect(
      publicPage.getByRole('link', { name: '查看关联赛事及官方入口', exact: true }),
    ).toHaveAttribute('href', `/competitions/${scopeId}`)
    await publicPage.setViewportSize({ width: 1280, height: 900 })
    expect(
      await publicPage.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth),
    ).toBe(true)
    await publicPage.screenshot({
      path: 'test-results/public-recruitment-detail-1280.png',
      fullPage: true,
      animations: 'disabled',
    })
    await publicPage.setViewportSize({ width: 1440, height: 1000 })
    await publicPage.screenshot({
      path: 'test-results/public-recruitment-detail-desktop.png',
      fullPage: true,
      animations: 'disabled',
    })
    await reviewer.page.reload()
    await expect(
      reviewer.page.getByRole('heading', { name: '未找到可访问的资料', exact: true }),
    ).toBeVisible()
    await expect(reviewer.page.locator('form')).toHaveCount(0)
    await author.goto('/account')
    await openAccountModule(author, '我的团队')
    await expect(author).toHaveURL(/\/account\/teams$/)
    await expect(author.getByRole('link', { name: teamName, exact: true })).toHaveCount(2)
    await expect(author.getByText('已解散 · 历史保留', { exact: false })).toBeVisible()
    await author.setViewportSize({ width: 1280, height: 900 })
    expect(
      await author.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth),
    ).toBe(true)
    await author.screenshot({
      path: 'test-results/private-team-history-desktop.png',
      fullPage: true,
      animations: 'disabled',
    })
    await author.setViewportSize({ width: 1440, height: 1000 })
    // Real applicant, isolated browser session, real HTTP/MySQL. No route mocking.
    const applicantContext = await browser.newContext({ viewport: { width: 1440, height: 1000 } })
    try {
      const applicant = await applicantContext.newPage()
      const email = `application-browser-${randomUUID()}@example.test`,
        password = `Apply-${randomUUID()}`
      await applicant.goto('/register')
      await applicant.getByLabel('昵称', { exact: false }).fill('自动化申请测试者（非真实）')
      await applicant.getByLabel('邮箱', { exact: false }).fill(email)
      await applicant.getByLabel('密码', { exact: false }).fill(password)
      await applicant.getByText('我已满 18 岁，了解当前仅为本地测试版本', { exact: true }).click()
      await applicant.getByRole('button', { name: '创建账号', exact: true }).click()
      await expect(applicant).toHaveURL(/\/login\?registered=1/)
      await applicant.getByLabel('邮箱', { exact: false }).fill(email)
      await applicant.getByLabel('密码', { exact: false }).fill(password)
      await applicant.getByRole('button', { name: '登录', exact: true }).click()
      await expect(applicant).toHaveURL(/\/account$/)
      await applicant.goto(`/teams/${second}`)
      await applicant.getByRole('link', { name: '选择岗位并申请', exact: true }).click()
      await applicant
        .getByLabel('申请岗位', { exact: true })
        .selectOption({ label: '设计协作（目标 2 人）' })
      await applicant
        .getByLabel('申请理由', { exact: true })
        .fill('自动化演示申请，愿意承担设计工作（非真实）。')
      await applicant.getByRole('checkbox').check()
      await applicant.getByRole('checkbox').press('Tab')
      await expect(
        applicant.getByRole('button', { name: '提交申请意向', exact: true }),
      ).toBeFocused()
      await applicant.setViewportSize({ width: 1280, height: 1000 })
      expect(
        await applicant.evaluate(() => document.documentElement.scrollWidth <= innerWidth),
      ).toBe(true)
      await applicant.screenshot({
        path: 'test-results/application-create-1280.png',
        fullPage: true,
      })
      await applicant.setViewportSize({ width: 1440, height: 1000 })
      await applicant.screenshot({
        path: 'test-results/application-create-desktop.png',
        fullPage: true,
      })
      const sendApplication = async () => {
        const pending = applicant.waitForResponse(
          (r) =>
            r.request().method() === 'POST' &&
            new URL(r.url()).pathname === `/api/v1/teams/${second}/applications`,
        )
        await applicant.getByRole('button', { name: '提交申请意向', exact: true }).click()
        return pending
      }
      let applied = await sendApplication()
      if (applied.status() === 429) {
        const seconds = Number(applied.headers()['retry-after'])
        expect(seconds).toBeGreaterThan(0)
        expect(seconds).toBeLessThanOrEqual(60)
        const originalKey = applied.request().headers()['idempotency-key'],
          originalBody = applied.request().postDataJSON()
        await expect(applicant.getByRole('status')).toContainText('团队操作过于频繁')
        await new Promise((resolve) => setTimeout(resolve, seconds * 1000))
        applied = await sendApplication()
        expect(applied.request().headers()['idempotency-key']).toBe(originalKey)
        expect(applied.request().postDataJSON()).toEqual(originalBody)
      }
      expect(applied.status()).toBe(200)
      await expect(
        applicant.getByRole('heading', { name: '申请已记录', exact: true }),
      ).toBeVisible()
      await applicant.getByRole('link', { name: '查看本人申请', exact: true }).click()
      await expect(
        applicant.getByText('自动化演示申请，愿意承担设计工作（非真实）。', { exact: true }),
      ).toBeVisible()
      const applicationId = new URL(applicant.url()).pathname.split('/').at(-1)!
      await author.goto(`/account/teams/${second}`)
      await openTeamMenu(author, '招募与成员')
      await author.getByRole('link', { name: '入队申请', exact: true }).click()
      const requestLink = author.getByRole('link', {
        name: new RegExp(`申请 #${applicationId} · 设计协作`),
      })
      await expect(requestLink).toBeVisible()
      await expect(
        author.getByText('自动化演示申请，愿意承担设计工作（非真实）。', { exact: true }),
      ).toHaveCount(0)
      await author.setViewportSize({ width: 1280, height: 1000 })
      expect(await author.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
        true,
      )
      await author.screenshot({
        path: 'test-results/captain-application-list-1280.png',
        fullPage: true,
      })
      await requestLink.focus()
      await requestLink.press('Enter')
      await expect(
        author.getByText('自动化演示申请，愿意承担设计工作（非真实）。', { exact: true }),
      ).toBeVisible()
      await expect(author.getByRole('button', { name: '确认拒绝申请', exact: true })).toBeDisabled()
      await author.setViewportSize({ width: 1440, height: 1000 })
      await author.screenshot({
        path: 'test-results/captain-application-detail-desktop.png',
        fullPage: true,
      })
      const unauthorized = await applicantContext.newPage()
      await unauthorized.goto(`/account/teams/${second}/applications/${applicationId}`)
      await expect(
        unauthorized.getByRole('heading', { name: '未找到可访问的资料', exact: true }),
      ).toBeVisible()
      await expect(unauthorized.locator('.captain-application-content')).toHaveCount(0)
      await unauthorized.close()
      await applicant.getByLabel('撤回原因', { exact: true }).fill('自动化测试完成，撤回意向。')
      await applicant.getByRole('checkbox').check()
      await applicant.getByRole('button', { name: '确认撤回申请', exact: true }).click()
      await expect(applicant.getByRole('heading', { name: '撤回记录', exact: true })).toBeVisible()
      await expect(applicant.locator('form')).toHaveCount(0)
      await author.getByRole('button', { name: '重新读取本队申请', exact: true }).click()
      await expect(author.getByRole('heading', { name: '撤回记录', exact: true })).toBeVisible()
      await expect(author.getByText('自动化测试完成，撤回意向。', { exact: true })).toBeVisible()
      await author.screenshot({
        path: 'test-results/captain-application-withdrawn-desktop.png',
        fullPage: true,
      })
      expect(
        await applicant.evaluate(() => document.documentElement.scrollWidth <= innerWidth),
      ).toBe(true)
      await applicant.screenshot({
        path: 'test-results/application-withdrawn-desktop.png',
        fullPage: true,
      })
      await applicant.getByRole('link', { name: '我的入队申请', exact: true }).click()
      await expect(applicant.getByText('已撤回', { exact: true })).toBeVisible()
      // The refusal action is API-only in this slice; verify the real persisted result and notification UI.
      const applicantCsrf = (await (await applicant.request.get('/api/v1/auth/csrf')).json())
        .data as { headerName: string; token: string }
      const postWithRetry = async (
        page: Page,
        path: string,
        body: unknown,
        token: { headerName: string; token: string },
      ) => {
        const key = randomUUID(),
          send = () =>
            page.request.post(path, {
              headers: { [token.headerName]: token.token, 'Idempotency-Key': key },
              data: body,
            })
        let response = await send()
        if (response.status() === 429) {
          const seconds = Number(response.headers()['retry-after'])
          expect(seconds).toBeGreaterThan(0)
          expect(seconds).toBeLessThanOrEqual(60)
          await new Promise((resolve) => setTimeout(resolve, seconds * 1000))
          response = await send()
        }
        expect(response.status()).toBe(200)
        return (await response.json()).data
      }
      const newIntent = await postWithRetry(
        applicant,
        `/api/v1/teams/${second}/applications`,
        {
          expectedRecruitmentVersion: publicBody.team.recruitmentVersion,
          positionCode: publicBody.positions.find((p: { title: string }) => p.title === '设计协作')
            .code,
          message: '第二份演示意向，用于拒绝验证',
          eligibilityAcknowledged: true,
        },
        applicantCsrf,
      )
      const rejectionReason = '本次岗位安排不适合（自动化演示，不是官方资格裁定）'
      await author.goto(`/account/teams/${second}/applications/${newIntent.id}`)
      await author.getByLabel('拒绝原因', { exact: false }).fill(rejectionReason)
      await author
        .getByRole('checkbox', { name: '确认拒绝这份申请，并向申请人提供上述原因' })
        .check()
      await author.locator('.rejection-form').getByRole('checkbox').press('Tab')
      await expect(author.getByRole('button', { name: '确认拒绝申请', exact: true })).toBeFocused()
      const buttonContrast = await author
        .getByRole('button', { name: '确认拒绝申请', exact: true })
        .evaluate((button) => {
          const style = getComputedStyle(button)
          const luminance = (color: string) => {
            const channels = color
              .match(/\d+(?:\.\d+)?/g)!
              .slice(0, 3)
              .map(Number)
              .map((c) => {
                const v = c / 255
                return v <= 0.04045 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4
              })
            return channels[0]! * 0.2126 + channels[1]! * 0.7152 + channels[2]! * 0.0722
          }
          const foreground = luminance(style.color),
            background = luminance(style.backgroundColor)
          return (
            (Math.max(foreground, background) + 0.05) / (Math.min(foreground, background) + 0.05)
          )
        })
      expect(buttonContrast).toBeGreaterThanOrEqual(4.5)
      await author.setViewportSize({ width: 1280, height: 1000 })
      expect(await author.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
        true,
      )
      await author.screenshot({
        path: 'test-results/application-rejection-form-1280.png',
        fullPage: true,
      })
      await author.setViewportSize({ width: 1440, height: 1000 })
      await author.screenshot({
        path: 'test-results/application-rejection-form-desktop.png',
        fullPage: true,
      })
      const rejectFromForm = async () => {
        const pending = author.waitForResponse(
          (r) =>
            r.request().method() === 'POST' &&
            new URL(r.url()).pathname ===
              `/api/v1/me/teams/${second}/applications/${newIntent.id}/reject`,
        )
        await author.getByRole('button', { name: '确认拒绝申请', exact: true }).click()
        return pending
      }
      let rejected = await rejectFromForm()
      if (rejected.status() === 429) {
        const seconds = Number(rejected.headers()['retry-after'])
        expect(seconds).toBeGreaterThan(0)
        expect(seconds).toBeLessThanOrEqual(60)
        const key = rejected.request().headers()['idempotency-key'],
          body = rejected.request().postDataJSON()
        await new Promise((resolve) => setTimeout(resolve, seconds * 1000))
        rejected = await rejectFromForm()
        expect(rejected.request().headers()['idempotency-key']).toBe(key)
        expect(rejected.request().postDataJSON()).toEqual(body)
      }
      expect(rejected.status()).toBe(200)
      expect(rejected.request().postDataJSON()).toEqual({
        expectedVersion: 1,
        reason: rejectionReason,
      })
      await expect(author.getByRole('heading', { name: '拒绝记录', exact: true })).toBeVisible()
      await expect(author.locator('form')).toHaveCount(0)
      await applicant.goto('/notifications')
      await applicant
        .locator('.notification-list li')
        .filter({ hasText: '入队申请未获接受' })
        .getByRole('link', { name: '查看相关事项', exact: true })
        .click()
      await expect(applicant).toHaveURL(new RegExp(`/account/team-applications/${newIntent.id}$`))
      await expect(applicant.getByRole('heading', { name: '拒绝记录', exact: true })).toBeVisible()
      await expect(applicant.getByText(rejectionReason, { exact: true })).toBeVisible()
      await expect(applicant.locator('form')).toHaveCount(0)
      await applicant.screenshot({
        path: 'test-results/application-rejected-owner.png',
        fullPage: true,
      })
      await author.goto(`/account/teams/${second}/applications/${newIntent.id}`)
      await expect(author.getByRole('heading', { name: '拒绝记录', exact: true })).toBeVisible()
      await expect(author.getByText(rejectionReason, { exact: true })).toBeVisible()
      await author.screenshot({
        path: 'test-results/application-rejected-captain.png',
        fullPage: true,
      })
      expect(
        (await (await author.request.get(`/api/v1/me/teams/${second}`)).json()).data.memberCount,
      ).toBe(1)
      // Real captain approval form establishes the membership; no mocked API or direct member SQL.
      const joining = await postWithRetry(
        applicant,
        `/api/v1/teams/${second}/applications`,
        {
          expectedRecruitmentVersion: publicBody.team.recruitmentVersion,
          positionCode: publicBody.positions.find((p: { title: string }) => p.title === '设计协作')
            .code,
          message: '成员页面验证（合成测试账号）',
          eligibilityAcknowledged: true,
        },
        applicantCsrf,
      )
      await author.goto(`/account/teams/${second}/applications/${joining.id}`)
      const approvalForm = author.locator('.approval-form')
      await expect(
        approvalForm.getByRole('button', { name: '确认批准并入队', exact: true }),
      ).toBeDisabled()
      await approvalForm
        .getByLabel('批准说明', { exact: false })
        .fill('仅自动化核对演示，不代表官方资格核验')
      await approvalForm
        .getByRole('checkbox', { name: '我已核对官方资格原文和当前岗位要求' })
        .check()
      await approvalForm.getByRole('checkbox', { name: '确认批准此申请并建立站内成员关系' }).check()
      await approvalForm
        .getByRole('checkbox', { name: '确认批准此申请并建立站内成员关系' })
        .press('Tab')
      await expect(
        approvalForm.getByRole('button', { name: '确认批准并入队', exact: true }),
      ).toBeFocused()
      for (const width of [1280, 1440]) {
        await author.setViewportSize({ width, height: 1000 })
        expect(
          await author.evaluate(() => document.documentElement.scrollWidth <= innerWidth),
        ).toBe(true)
        await author.screenshot({
          path: `test-results/application-approval-${width}.png`,
          fullPage: true,
        })
      }
      const approveFromForm = async () => {
        const pending = author.waitForResponse(
          (r) =>
            r.request().method() === 'POST' &&
            new URL(r.url()).pathname ===
              `/api/v1/me/teams/${second}/applications/${joining.id}/approve`,
        )
        await approvalForm.getByRole('button', { name: '确认批准并入队', exact: true }).click()
        return pending
      }
      let joined = await approveFromForm()
      if (joined.status() === 429) {
        const seconds = Number(joined.headers()['retry-after'])
        expect(seconds).toBeGreaterThan(0)
        expect(seconds).toBeLessThanOrEqual(60)
        const key = joined.request().headers()['idempotency-key']
        await new Promise((resolve) => setTimeout(resolve, seconds * 1000))
        joined = await approveFromForm()
        expect(joined.request().headers()['idempotency-key']).toBe(key)
      }
      expect(joined.status()).toBe(200)
      await expect(author.getByRole('heading', { name: '站内入队记录', exact: true })).toBeVisible()
      await expect(author.locator('form')).toHaveCount(0)
      await applicant.goto(`/account/team-applications/${joining.id}`)
      await expect(
        applicant.getByRole('heading', { name: '站内入队记录', exact: true }),
      ).toBeVisible()
      const relations = (await (await applicant.request.get('/api/v1/me/team-memberships')).json())
        .data
      const membership = relations.items.find((m: { teamId: string }) => m.teamId === second)
      expect(membership).toBeTruthy()
      await applicant.goto('/account')
      await openAccountModule(applicant, '我的团队')
      await applicant
        .getByRole('navigation', { name: '我的团队', exact: true })
        .getByRole('link', { name: '成员记录', exact: true })
        .click()
      await applicant.getByRole('link', { name: `团队 #${second} · 在队`, exact: true }).click()
      await applicant.getByRole('link', { name: '查看队内成员', exact: true }).click()
      await expect(
        applicant.getByRole('heading', { name: '当前有效成员 · 2人（含队长）' }),
      ).toBeVisible()
      await expect(
        applicant.getByRole('cell', { name: '自动化申请测试者（非真实）', exact: true }),
      ).toBeVisible()
      await applicant.screenshot({ path: 'test-results/member-roster-desktop.png', fullPage: true })
      await applicant.goto(`/account/team-memberships/${membership.membershipId}`)
      await expect(
        applicant.getByRole('button', { name: '确认退出团队', exact: true }),
      ).toBeDisabled()
      await applicant.getByLabel('退出原因', { exact: true }).selectOption('SCHEDULE_CHANGED')
      await applicant.getByRole('checkbox', { name: '确认退出此段成员关系并释放席位' }).check()
      await applicant.getByRole('checkbox').press('Tab')
      await expect(
        applicant.getByRole('button', { name: '确认退出团队', exact: true }),
      ).toBeFocused()
      for (const width of [1280, 1440]) {
        await applicant.setViewportSize({ width, height: 1000 })
        expect(
          await applicant.evaluate(() => document.documentElement.scrollWidth <= innerWidth),
        ).toBe(true)
        await applicant.screenshot({
          path: `test-results/member-exit-${width}.png`,
          fullPage: true,
        })
      }
      const leaveFromForm = async () => {
        const pending = applicant.waitForResponse(
          (r) =>
            r.request().method() === 'POST' &&
            new URL(r.url()).pathname ===
              `/api/v1/me/team-memberships/${membership.membershipId}/leave`,
        )
        await applicant.getByRole('button', { name: '确认退出团队', exact: true }).click()
        return pending
      }
      let leaving = await leaveFromForm()
      if (leaving.status() === 429) {
        const seconds = Number(leaving.headers()['retry-after'])
        expect(seconds).toBeGreaterThan(0)
        expect(seconds).toBeLessThanOrEqual(60)
        const originalKey = leaving.request().headers()['idempotency-key']
        await new Promise((resolve) => setTimeout(resolve, seconds * 1000))
        leaving = await leaveFromForm()
        expect(leaving.request().headers()['idempotency-key']).toBe(originalKey)
      }
      expect(leaving.status()).toBe(200)
      expect(leaving.request().postDataJSON()).toEqual({
        expectedTeamVersion: membership.teamVersion,
        reasonCode: 'SCHEDULE_CHANGED',
      })
      await expect(
        applicant.getByRole('heading', { name: '成员结束记录', exact: true }),
      ).toBeVisible()
      await expect(applicant.locator('form')).toHaveCount(0)
      await applicant.screenshot({ path: 'test-results/member-exited-desktop.png', fullPage: true })
      await applicant.goto(`/account/teams/${second}/members`)
      await expect(
        applicant.getByRole('heading', { name: '未找到可访问的资料', exact: true }),
      ).toBeVisible()
      await expect(applicant.locator('table')).toHaveCount(0)
      await author.goto(`/account/teams/${second}`)
      await openTeamMenu(author, '招募与成员')
      await author.getByRole('link', { name: '查看队内成员', exact: true }).click()
      await expect(
        author.getByRole('heading', { name: '当前有效成员 · 1人（含队长）' }),
      ).toBeVisible()
      const removalIntent = await postWithRetry(
        applicant,
        `/api/v1/teams/${second}/applications`,
        {
          expectedRecruitmentVersion: publicBody.team.recruitmentVersion,
          positionCode: publicBody.positions.find((p: { title: string }) => p.title === '设计协作')
            .code,
          message: '移除页面演示，非真实账号',
          eligibilityAcknowledged: true,
        },
        applicantCsrf,
      )
      await postWithRetry(
        author,
        `/api/v1/me/teams/${second}/applications/${removalIntent.id}/approve`,
        {
          expectedVersion: 1,
          reason: '仅准备移除表单测试关系',
          eligibilityAcknowledged: true,
        },
        csrf,
      )
      const active = (
        await (await applicant.request.get('/api/v1/me/team-memberships')).json()
      ).data.items.find(
        (m: { teamId: string; state: string }) => m.teamId === second && m.state === 'ACTIVE',
      )
      await applicant.goto(`/account/teams/${second}/members`)
      await expect(applicant.getByRole('button', { name: '移除成员', exact: true })).toHaveCount(0)
      await author.getByRole('button', { name: '刷新队内名单', exact: true }).click()
      await expect(
        author.getByRole('heading', { name: '当前有效成员 · 2人（含队长）' }),
      ).toBeVisible()
      const current = (
        await (await author.request.get(`/api/v1/me/teams/${second}/members`)).json()
      ).data
      await author
        .getByRole('button', { name: '移除成员 自动化申请测试者（非真实）', exact: true })
        .click()
      const removeForm = author.locator('.removal-form')
      await expect(
        removeForm.getByRole('button', { name: '确认移除成员', exact: true }),
      ).toBeDisabled()
      const removalReason = '合作安排调整（自动化合成演示）'
      await removeForm.getByLabel('移除原因', { exact: false }).fill(removalReason)
      await removeForm.getByRole('checkbox').check()
      await removeForm.getByRole('checkbox').press('Tab')
      await expect(
        removeForm.getByRole('button', { name: '确认移除成员', exact: true }),
      ).toBeFocused()
      for (const width of [1280, 1440]) {
        await author.setViewportSize({ width, height: 1000 })
        expect(
          await author.evaluate(() => document.documentElement.scrollWidth <= innerWidth),
        ).toBe(true)
        await author.screenshot({
          path: `test-results/member-removal-${width}.png`,
          fullPage: true,
        })
      }
      const removeFromForm = async () => {
        const pending = author.waitForResponse(
          (r) =>
            r.request().method() === 'POST' &&
            new URL(r.url()).pathname ===
              `/api/v1/me/teams/${second}/memberships/${active.membershipId}/remove`,
        )
        await removeForm.getByRole('button', { name: '确认移除成员', exact: true }).click()
        return pending
      }
      let removed = await removeFromForm()
      if (removed.status() === 429) {
        const seconds = Number(removed.headers()['retry-after'])
        expect(seconds).toBeGreaterThan(0)
        expect(seconds).toBeLessThanOrEqual(60)
        const key = removed.request().headers()['idempotency-key']
        await new Promise((resolve) => setTimeout(resolve, seconds * 1000))
        removed = await removeFromForm()
        expect(removed.request().headers()['idempotency-key']).toBe(key)
      }
      expect(removed.status()).toBe(200)
      expect(removed.request().postDataJSON()).toEqual({
        expectedTeamVersion: current.teamVersion,
        reason: removalReason,
      })
      await expect(
        author.getByRole('heading', { name: '当前有效成员 · 1人（含队长）' }),
      ).toBeVisible()
      await expect(author.locator('.removal-form')).toHaveCount(0)
      await applicant.goto(`/account/team-memberships/${active.membershipId}`)
      await expect(applicant.getByText(removalReason, { exact: true })).toBeVisible()
      await expect(
        applicant.getByRole('heading', { name: `团队 #${second} · 已被移除`, exact: true }),
      ).toBeVisible()
      await expect(applicant.locator('form')).toHaveCount(0)
      await applicant.screenshot({ path: 'test-results/member-removed-owner.png', fullPage: true })
      await applicant.goto(`/account/teams/${second}/members`)
      await expect(
        applicant.getByRole('heading', { name: '未找到可访问的资料', exact: true }),
      ).toBeVisible()
      await applicant.goto('/notifications')
      await expect(applicant.getByText('站内成员关系已被移除', { exact: true })).toBeVisible()
      // Rejoin through real APIs, then exercise every transfer decision in the desktop UI.
      const transferJoining = await postWithRetry(
        applicant,
        `/api/v1/teams/${second}/applications`,
        {
          expectedRecruitmentVersion: publicBody.team.recruitmentVersion,
          positionCode: publicBody.positions.find((p: { title: string }) => p.title === '设计协作')
            .code,
          message: '准备队长交接页面验证（合成演示）',
          eligibilityAcknowledged: true,
        },
        applicantCsrf,
      )
      await postWithRetry(
        author,
        `/api/v1/me/teams/${second}/applications/${transferJoining.id}/approve`,
        {
          expectedVersion: 1,
          reason: '仅准备交接测试关系',
          eligibilityAcknowledged: true,
        },
        csrf,
      )
      const transferRoster = (
        await (await author.request.get(`/api/v1/me/teams/${second}/members`)).json()
      ).data
      const transferTarget = transferRoster.items.find((m: { role: string }) => m.role === 'MEMBER')
      const originalCaptain = transferRoster.items.find(
        (m: { role: string }) => m.role === 'CAPTAIN',
      )
      expect(transferTarget).toBeTruthy()
      const clickWrite = async (page: Page, path: string, button: string) => {
        const send = async () => {
          const pending = page.waitForResponse(
            (r) => r.request().method() === 'POST' && new URL(r.url()).pathname === path,
          )
          await page.getByRole('button', { name: button, exact: true }).click()
          return pending
        }
        let response = await send()
        if (response.status() === 429) {
          const retryAfter = response.headers()['retry-after']
          expect(retryAfter).toMatch(/^\d+$/)
          const seconds = Number(retryAfter),
            key = response.request().headers()['idempotency-key'],
            originalBody = response.request().postDataJSON()
          expect(seconds).toBeGreaterThan(0)
          expect(seconds).toBeLessThanOrEqual(60)
          test.info().annotations.push({
            type: 'rate-limit-retry',
            description: `HTTP 429; waited ${seconds}s; same body and key`,
          })
          await new Promise((resolve) => setTimeout(resolve, seconds * 1000))
          response = await send()
          expect(response.request().headers()['idempotency-key']).toBe(key)
          expect(response.request().postDataJSON()).toEqual(originalBody)
        }
        expect(response.status()).toBe(200)
        return (await response.json()).data
      }
      const createTransfer = async (capture = false) => {
        await author.goto(`/account/teams/${second}`)
        await openTeamMenu(author, '团队状态与交接')
        await author.getByRole('link', { name: '发起队长转让', exact: true }).click()
        await expect(
          author.getByRole('button', { name: '发送转让意向', exact: true }),
        ).toBeDisabled()
        await author
          .getByLabel('本页接任成员', { exact: true })
          .selectOption(transferTarget.membershipId)
        await author
          .getByLabel('转让说明（最多800字符）', { exact: true })
          .fill('自动化交接说明，非真实用户或官方身份')
        await author
          .getByRole('checkbox', { name: '确认向所选成员发出转让意向，不立即更换队长' })
          .check()
        if (capture) {
          await author.getByRole('checkbox').press('Tab')
          await expect(
            author.getByRole('button', { name: '发送转让意向', exact: true }),
          ).toBeFocused()
          for (const width of [1280, 1440]) {
            await author.setViewportSize({ width, height: 1000 })
            expect(
              await author.evaluate(() => document.documentElement.scrollWidth <= innerWidth),
            ).toBe(true)
            await author.screenshot({
              path: `test-results/captain-transfer-create-${width}.png`,
              fullPage: true,
            })
          }
        }
        const result = await clickWrite(
          author,
          `/api/v1/me/teams/${second}/captain-transfers`,
          '发送转让意向',
        )
        await expect(
          author.getByRole('heading', { name: '转让意向已记录', exact: true }),
        ).toBeVisible()
        return result
      }
      const withdrawnTransfer = await createTransfer(true)
      await author.getByRole('link', { name: '查看本次转让', exact: true }).click()
      await author
        .getByLabel('处理说明（最多800字符）', { exact: true })
        .fill('先撤回本次交接（合成演示）')
      await author.getByRole('checkbox', { name: '确认撤回本次转让' }).check()
      await clickWrite(
        author,
        `/api/v1/me/captain-transfers/${withdrawnTransfer.id}/withdraw`,
        '确认撤回转让',
      )
      await expect(
        author.getByRole('heading', { name: `团队 #${second} · 已撤回`, exact: true }),
      ).toBeVisible()
      const refusedTransfer = await createTransfer()
      await applicant.goto('/account')
      await openAccountModule(applicant, '我的团队')
      await applicant
        .getByRole('navigation', { name: '我的团队', exact: true })
        .getByRole('link', { name: '队长交接', exact: true })
        .click()
      await expect(
        applicant.getByRole('link', { name: `团队 #${second} · 待回应`, exact: true }),
      ).toBeVisible()
      await applicant.screenshot({
        path: 'test-results/captain-transfer-records-desktop.png',
        fullPage: true,
      })
      await applicant.getByRole('link', { name: `团队 #${second} · 待回应`, exact: true }).click()
      await applicant.getByLabel('处理方式', { exact: true }).selectOption('reject')
      await applicant
        .getByLabel('处理说明（最多800字符）', { exact: true })
        .fill('暂不接任（合成演示）')
      await applicant.getByRole('checkbox', { name: '确认拒绝本次转让' }).check()
      await clickWrite(
        applicant,
        `/api/v1/me/captain-transfers/${refusedTransfer.id}/reject`,
        '确认拒绝转让',
      )
      await expect(
        applicant.getByRole('heading', { name: `团队 #${second} · 已拒绝`, exact: true }),
      ).toBeVisible()
      const acceptedTransfer = await createTransfer()
      await applicant.goto(`/account/captain-transfers/${acceptedTransfer.id}`)
      await applicant.getByLabel('处理方式', { exact: true }).selectOption('accept')
      await applicant
        .getByLabel('处理说明（最多800字符）', { exact: true })
        .fill('愿意接任并重新核对招募（合成演示）')
      await expect(
        applicant.getByRole('button', { name: '确认接受转让', exact: true }),
      ).toBeDisabled()
      await applicant
        .getByRole('checkbox', { name: '确认接任队长，并暂停招募等待重新审核' })
        .check()
      await applicant.getByRole('checkbox').press('Tab')
      await expect(
        applicant.getByRole('button', { name: '确认接受转让', exact: true }),
      ).toBeFocused()
      for (const width of [1280, 1440]) {
        await applicant.setViewportSize({ width, height: 1000 })
        expect(
          await applicant.evaluate(() => document.documentElement.scrollWidth <= innerWidth),
        ).toBe(true)
        await applicant.screenshot({
          path: `test-results/captain-transfer-accept-${width}.png`,
          fullPage: true,
        })
      }
      await clickWrite(
        applicant,
        `/api/v1/me/captain-transfers/${acceptedTransfer.id}/accept`,
        '确认接受转让',
      )
      await expect(
        applicant.getByRole('heading', { name: '转让已接受', exact: true }),
      ).toBeVisible()
      // Check rendered contrast rather than binding the test to a particular palette value.
      const contrast = await applicant.evaluate(() => {
        const help = document.querySelector('.captain-transfer-page .page-title-row p')!
        const alert = document.querySelector('.captain-transfer-page .el-alert--success')!
        const luminance = (css: string) => {
          const [r, g, b, a = 1] = css.match(/[\d.]+/g)!.map(Number)
          const [red, green, blue] = [r!, g!, b!].map((channel) => {
            const value = (channel * a + 255 * (1 - a)) / 255
            return value <= 0.04045 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4
          })
          return red! * 0.2126 + green! * 0.7152 + blue! * 0.0722
        }
        const ratio = (foreground: string, background: string) => {
          const fg = luminance(foreground),
            bg = luminance(background)
          return (Math.max(fg, bg) + 0.05) / (Math.min(fg, bg) + 0.05)
        }
        return {
          help: ratio(
            getComputedStyle(help).color,
            getComputedStyle(document.body).backgroundColor,
          ),
          success: ratio(getComputedStyle(alert).color, getComputedStyle(alert).backgroundColor),
        }
      })
      expect(contrast.help).toBeGreaterThanOrEqual(4.5)
      expect(contrast.success).toBeGreaterThanOrEqual(4.5)
      test
        .info()
        .annotations.push({ type: 'transfer-text-contrast', description: JSON.stringify(contrast) })
      await expect(applicant.locator('form')).toHaveCount(0)
      expect((await author.request.get(`/api/v1/me/teams/${second}`)).status()).toBe(404)
      expect((await publicPage.request.get(`/api/v1/teams/${second}`)).status()).toBe(404)
      const afterTransfer = (
        await (await applicant.request.get(`/api/v1/me/teams/${second}/members`)).json()
      ).data
      expect(afterTransfer.canManageMembers).toBe(true)
      expect(afterTransfer.total).toBe(2)
      expect(
        afterTransfer.items
          .map((m: { membershipId: string; positionId: string }) => [m.membershipId, m.positionId])
          .sort(),
      ).toEqual(
        transferRoster.items
          .map((m: { membershipId: string; positionId: string }) => [m.membershipId, m.positionId])
          .sort(),
      )
      await applicant.screenshot({
        path: 'test-results/captain-transfer-accepted-desktop.png',
        fullPage: true,
      })
      await applicant
        .getByRole('link', { name: '查看当前招募提交记录（限当前队长）', exact: true })
        .click()
      await expect(applicant.getByText('当前已有多位成员', { exact: false })).toBeVisible()
      await applicant
        .getByRole('checkbox', { name: '我已核对已保存草稿及参赛资格，确认提交待处理' })
        .check()
      await applicant.screenshot({
        path: 'test-results/captain-transfer-resubmit-desktop.png',
        fullPage: true,
      })
      const afterTransferSubmission = await clickWrite(
        applicant,
        `/api/v1/me/teams/${second}/recruitment-submissions`,
        '提交招募待处理',
      )
      await expect(
        applicant.getByText('招募已提交待处理，仍未公开。', { exact: true }),
      ).toBeVisible()
      expect((await publicPage.request.get(`/api/v1/teams/${second}`)).status()).toBe(404)
      const reviewerCsrf = (await (await reviewer.page.request.get('/api/v1/auth/csrf')).json())
        .data
      const reclaimed = await postWithRetry(
        reviewer.page,
        `/api/v1/admin/team-recruitment-submissions/${afterTransferSubmission.id}/claim`,
        { expectedVersion: 1 },
        reviewerCsrf,
      )
      await postWithRetry(
        reviewer.page,
        `/api/v1/admin/team-recruitment-submissions/${afterTransferSubmission.id}/approve`,
        {
          expectedVersion: reclaimed.reviewVersion,
          reason: '仅自动化复审核对演示，不是来源或资格认证',
          checks: {
            sourceChecked: true,
            eligibilityChecked: true,
            positionsChecked: true,
            contentSafetyChecked: true,
          },
        },
        reviewerCsrf,
      )
      expect((await publicPage.request.get(`/api/v1/teams/${second}`)).status()).toBe(200)
      // A third synthetic adult joins by invitation through the real desktop UI.
      const inviteeContext = await browser.newContext({ viewport: { width: 1440, height: 1000 } })
      try {
        const invitee = await inviteeContext.newPage(),
          email = `invite-browser-${randomUUID()}@example.test`,
          password = `Invite-${randomUUID()}`
        await invitee.goto('/register')
        await invitee.getByLabel('昵称', { exact: false }).fill('自动化受邀者（非真实）')
        await invitee.getByLabel('邮箱', { exact: false }).fill(email)
        await invitee.getByLabel('密码', { exact: false }).fill(password)
        await invitee.getByText('我已满 18 岁，了解当前仅为本地测试版本', { exact: true }).click()
        await invitee.getByRole('button', { name: '创建账号', exact: true }).click()
        await expect(invitee).toHaveURL(/\/login\?registered=1/)
        await invitee.getByLabel('邮箱', { exact: false }).fill(email)
        await invitee.getByLabel('密码', { exact: false }).fill(password)
        await invitee.getByRole('button', { name: '登录', exact: true }).click()
        await expect(invitee).toHaveURL(/\/account$/)
        const inviteeId = (await (await invitee.request.get('/api/v1/me')).json()).data.id
        const inviteeCsrf = (await (await invitee.request.get('/api/v1/auth/csrf')).json()).data
        await openAccountModule(invitee, '合作资料')
        await invitee
          .getByRole('navigation', { name: '推荐给队长的设置', exact: true })
          .getByRole('link', { name: '邀请接收设置', exact: true })
          .click()
        await expect(
          invitee.getByRole('heading', { name: '当前：不接收新邀请', exact: true }),
        ).toBeVisible()
        await expect(
          invitee.getByRole('checkbox', { name: '允许队长向我发送组队邀请' }),
        ).not.toBeChecked()
        await invitee.getByRole('checkbox', { name: '允许队长向我发送组队邀请' }).check()
        await invitee.getByRole('checkbox', { name: '确认保存本次邀请设置' }).check()
        const saveSetting = async () => {
          const response = invitee.waitForResponse(
            (r) =>
              r.request().method() === 'PUT' &&
              new URL(r.url()).pathname === '/api/v1/me/invitation-settings',
          )
          await invitee.getByRole('button', { name: '保存邀请设置', exact: true }).click()
          expect((await response).status()).toBe(200)
        }
        await saveSetting()
        await expect(
          invitee.getByRole('heading', { name: '当前：允许接收组队邀请', exact: true }),
        ).toBeVisible()
        await invitee.screenshot({
          path: 'test-results/invitation-settings-desktop.png',
          fullPage: true,
        })
        const sendInvitation = async (capture = false) => {
          await applicant.goto(`/account/teams/${second}`)
          await openTeamMenu(applicant, '招募与成员')
          await applicant.getByRole('link', { name: '发出邀请', exact: true }).click()
          await expect(
            applicant.getByRole('button', { name: '发送组队邀请', exact: true }),
          ).toBeDisabled()
          await applicant.getByLabel('受邀用户编号', { exact: true }).fill(String(inviteeId))
          await applicant
            .getByLabel('邀请岗位', { exact: true })
            .selectOption(
              publicBody.positions.find((p: { title: string }) => p.title === '设计协作').code,
            )
          await applicant
            .getByLabel('邀请说明（最多800字符）', { exact: true })
            .fill('自动化合成邀请，不代表资格核验')
          await applicant
            .getByRole('checkbox', { name: '我已核对当前赛事资格原文与岗位要求' })
            .check()
          await applicant
            .getByRole('checkbox', { name: '确认向所填用户发出邀请，不立即入队' })
            .check()
          if (capture)
            for (const width of [1280, 1440]) {
              await applicant.setViewportSize({ width, height: 1000 })
              expect(
                await applicant.evaluate(() => document.documentElement.scrollWidth <= innerWidth),
              ).toBe(true)
              await applicant.screenshot({
                path: `test-results/invitation-create-${width}.png`,
                fullPage: true,
              })
            }
          const result = await clickWrite(
            applicant,
            `/api/v1/me/teams/${second}/invitations`,
            '发送组队邀请',
          )
          await expect(
            applicant.getByRole('heading', { name: '邀请已记录', exact: true }),
          ).toBeVisible()
          return result
        }
        const withdrawnInvite = await sendInvitation(true)
        await applicant.getByRole('link', { name: '查看本次邀请', exact: true }).click()
        await applicant.getByLabel('处理说明（最多800字符）', { exact: true }).fill('撤回合成邀请')
        await applicant.getByRole('checkbox', { name: '确认撤回本次邀请' }).check()
        await clickWrite(
          applicant,
          `/api/v1/me/team-invitations/${withdrawnInvite.id}/withdraw`,
          '确认撤回邀请',
        )
        await expect(
          applicant.getByRole('heading', { name: `团队 #${second} · 已撤回`, exact: true }),
        ).toBeVisible()
        const rejectedInvite = await sendInvitation()
        await invitee.goto('/account/team-invitations')
        const pendingInvite = invitee.getByRole('link', {
          name: `团队 #${second} · 待回应`,
          exact: true,
        })
        await expect(pendingInvite).toBeVisible()
        await invitee.screenshot({
          path: 'test-results/invitation-records-desktop.png',
          fullPage: true,
        })
        const filterInvitations = async (value: string) => {
          await invitee.getByLabel('邀请记录范围', { exact: true }).selectOption(value)
          const reading = invitee.waitForResponse((r) => {
            const url = new URL(r.url())
            return (
              r.request().method() === 'GET' &&
              url.pathname === '/api/v1/me/team-invitations' &&
              (url.searchParams.get('status') ?? 'ALL') === value
            )
          })
          await invitee.getByRole('button', { name: '应用筛选', exact: true }).click()
          const response = await reading
          expect(response.status()).toBe(200)
          return (await response.json()).data
        }
        expect((await filterInvitations('PENDING')).total).toBe(1)
        await invitee.reload()
        await expect(invitee.getByLabel('邀请记录范围', { exact: true })).toHaveValue('PENDING')
        await expect(pendingInvite).toBeVisible()
        expect((await filterInvitations('OVERDUE')).total).toBe(0)
        await expect(
          invitee.getByRole('heading', { name: '没有符合条件的邀请', exact: true }),
        ).toBeVisible()
        await invitee.screenshot({
          path: 'test-results/invitation-filter-empty.png',
          fullPage: true,
        })
        await invitee.goBack()
        await expect(invitee.getByLabel('邀请记录范围', { exact: true })).toHaveValue('PENDING')
        expect((await filterInvitations('CLOSED')).total).toBe(1)
        await expect(
          invitee.getByRole('link', { name: `团队 #${second} · 已撤回`, exact: true }),
        ).toBeVisible()
        await invitee.goto('/account/team-invitations?status=CLOSED&page=2')
        await expect(
          invitee.getByRole('heading', { name: '没有符合条件的邀请', exact: true }),
        ).toBeVisible()
        await expect(invitee.getByText('第2页 · 共1条', { exact: true })).toBeVisible()
        await invitee.getByRole('button', { name: '上一页', exact: true }).click()
        await expect(invitee).toHaveURL(/\/account\/team-invitations\?status=CLOSED$/)
        await expect(
          invitee.getByRole('link', { name: `团队 #${second} · 已撤回`, exact: true }),
        ).toBeVisible()
        for (const width of [1280, 1440]) {
          await invitee.setViewportSize({ width, height: 1000 })
          expect(
            await invitee.evaluate(() => document.documentElement.scrollWidth <= innerWidth),
          ).toBe(true)
          await invitee.screenshot({
            path: `test-results/invitation-filter-${width}.png`,
            fullPage: true,
          })
        }
        await invitee.getByLabel('邀请方向', { exact: true }).selectOption('RECEIVED')
        expect((await filterInvitations('CLOSED')).total).toBe(1)
        await invitee.reload()
        await expect(invitee.getByLabel('邀请方向', { exact: true })).toHaveValue('RECEIVED')
        for (const width of [1280, 1440]) {
          await invitee.setViewportSize({ width, height: 1000 })
          expect(
            await invitee.evaluate(() => document.documentElement.scrollWidth <= innerWidth),
          ).toBe(true)
          await invitee.screenshot({
            path: `test-results/invitation-direction-${width}.png`,
            fullPage: true,
          })
        }
        await invitee.getByLabel('邀请方向', { exact: true }).selectOption('SENT')
        expect((await filterInvitations('CLOSED')).total).toBe(0)
        await expect(
          invitee.getByRole('heading', { name: '没有符合条件的邀请', exact: true }),
        ).toBeVisible()
        await invitee.screenshot({
          path: 'test-results/invitation-direction-empty.png',
          fullPage: true,
        })
        await invitee.getByLabel('邀请方向', { exact: true }).selectOption('RECEIVED')
        await filterInvitations('CLOSED')
        await applicant.goto('/account/team-invitations?status=CLOSED')
        await expect(applicant.getByText('本人发起', { exact: false })).toBeVisible()
        await expect(
          applicant.getByRole('link', { name: `团队 #${second} · 已撤回`, exact: true }),
        ).toBeVisible()
        for (const direction of ['SENT', 'MANAGED']) {
          await applicant.getByLabel('邀请方向', { exact: true }).selectOption(direction)
          await applicant.getByRole('button', { name: '应用筛选', exact: true }).click()
          await expect(applicant).toHaveURL(new RegExp(`direction=${direction}`))
          await expect(
            applicant.getByRole('link', { name: `团队 #${second} · 已撤回`, exact: true }),
          ).toBeVisible()
        }
        await invitee.getByRole('button', { name: '重置条件', exact: true }).click()
        await expect(invitee).toHaveURL(/\/account\/team-invitations$/)
        await expect(pendingInvite).toBeVisible()
        await pendingInvite.click()
        await invitee.getByLabel('处理方式', { exact: true }).selectOption('reject')
        await invitee
          .getByLabel('处理说明（最多800字符）', { exact: true })
          .fill('暂不接受合成邀请')
        await invitee.getByRole('checkbox', { name: '确认拒绝本次邀请' }).check()
        await clickWrite(
          invitee,
          `/api/v1/me/team-invitations/${rejectedInvite.id}/reject`,
          '确认拒绝邀请',
        )
        await expect(
          invitee.getByRole('heading', { name: `团队 #${second} · 已拒绝`, exact: true }),
        ).toBeVisible()
        const closedAfterRejection = await invitee.request.get(
          '/api/v1/me/team-invitations?status=CLOSED',
        )
        expect(closedAfterRejection.status()).toBe(200)
        expect((await closedAfterRejection.json()).data.total).toBe(2)
        const acceptedInvite = await sendInvitation()
        await invitee.goto('/account/invitation-settings')
        await expect(
          invitee.getByRole('heading', { name: '当前：允许接收组队邀请', exact: true }),
        ).toBeVisible()
        await invitee.getByRole('checkbox', { name: '允许队长向我发送组队邀请' }).uncheck()
        await invitee.getByRole('checkbox', { name: '确认保存本次邀请设置' }).check()
        await saveSetting()
        await expect(
          invitee.getByRole('heading', { name: '当前：不接收新邀请', exact: true }),
        ).toBeVisible()
        await invitee.goto(`/account/team-invitations/${acceptedInvite.id}`)
        await invitee.getByLabel('处理方式', { exact: true }).selectOption('accept')
        await invitee
          .getByLabel('处理说明（最多800字符）', { exact: true })
          .fill('明确接受并建立站内关系（合成演示）')
        await invitee.getByRole('checkbox', { name: '我已核对赛事资格与当前岗位要求' }).check()
        await expect(
          invitee.getByRole('button', { name: '确认接受并入队', exact: true }),
        ).toBeDisabled()
        await invitee.getByRole('checkbox', { name: '确认接受邀请并建立站内成员关系' }).check()
        await invitee.getByRole('checkbox', { name: '确认接受邀请并建立站内成员关系' }).press('Tab')
        await expect(
          invitee.getByRole('button', { name: '确认接受并入队', exact: true }),
        ).toBeFocused()
        for (const width of [1280, 1440]) {
          await invitee.setViewportSize({ width, height: 1000 })
          expect(
            await invitee.evaluate(() => document.documentElement.scrollWidth <= innerWidth),
          ).toBe(true)
          await invitee.screenshot({
            path: `test-results/invitation-accept-${width}.png`,
            fullPage: true,
          })
        }
        await clickWrite(
          invitee,
          `/api/v1/me/team-invitations/${acceptedInvite.id}/accept`,
          '确认接受并入队',
        )
        await expect(
          invitee.getByRole('heading', { name: '站内入队已完成', exact: true }),
        ).toBeVisible()
        await expect(invitee.locator('form')).toHaveCount(0)
        await invitee.screenshot({
          path: 'test-results/invitation-accepted-desktop.png',
          fullPage: true,
        })
        const joinedRoster = (
          await (await invitee.request.get(`/api/v1/me/teams/${second}/members`)).json()
        ).data
        expect(joinedRoster.total).toBe(3)
        const ownMember = joinedRoster.items.find(
          (m: { userId: string }) => m.userId === String(inviteeId),
        )
        expect(ownMember).toBeTruthy()
        await postWithRetry(
          invitee,
          `/api/v1/me/team-memberships/${ownMember.membershipId}/leave`,
          { expectedTeamVersion: joinedRoster.teamVersion, reasonCode: 'OTHER' },
          inviteeCsrf,
        )
        const beforeCloseResponse = await applicant.request.get(`/api/v1/teams/${second}`)
        expect(beforeCloseResponse.status()).toBe(200)
        const beforeClose = (await beforeCloseResponse.json()).data
        const beforeCloseRoster = (
          await (await applicant.request.get(`/api/v1/me/teams/${second}/members`)).json()
        ).data
        expect(beforeCloseRoster.total).toBe(2)
        await applicant.goto(`/account/teams/${second}`)
        await openTeamMenu(applicant, '团队状态与交接')
        await applicant.getByRole('link', { name: '关闭招募', exact: true }).click()
        await expect(
          applicant.getByRole('heading', { name: '关闭招募', exact: true }),
        ).toBeVisible()
        await expect(
          applicant.getByText('当前有效成员 2 人（含队长）。', { exact: true }),
        ).toBeVisible()
        await expect(
          applicant.getByRole('button', { name: '确认关闭招募', exact: true }),
        ).toBeDisabled()
        await applicant
          .getByLabel('关闭原因（最多800字符）', { exact: true })
          .fill('自动化关闭招募演示，保留现有两名成员（非真实合作）。')
        await expect(
          applicant.getByRole('button', { name: '确认关闭招募', exact: true }),
        ).toBeDisabled()
        await applicant
          .getByRole('checkbox', { name: '我已了解暂不能重开，确认关闭招募并保留现有成员' })
          .check()
        await applicant
          .getByRole('checkbox', { name: '我已了解暂不能重开，确认关闭招募并保留现有成员' })
          .press('Tab')
        await expect(
          applicant.getByRole('button', { name: '确认关闭招募', exact: true }),
        ).toBeFocused()
        for (const width of [1280, 1440]) {
          await applicant.setViewportSize({ width, height: 1000 })
          expect(
            await applicant.evaluate(() => document.documentElement.scrollWidth <= innerWidth),
          ).toBe(true)
          await applicant.screenshot({
            path: `test-results/recruitment-closure-${width}.png`,
            fullPage: true,
            animations: 'disabled',
          })
        }
        const closure = await clickWrite(
          applicant,
          `/api/v1/me/teams/${second}/close-recruitment`,
          '确认关闭招募',
        )
        expect(closure.recruitmentStatus).toBe('CLOSED')
        await expect(
          applicant.getByRole('heading', { name: '招募已关闭', exact: true }),
        ).toBeVisible()
        await expect(applicant.locator('form')).toHaveCount(0)
        await applicant.screenshot({
          path: 'test-results/recruitment-closure-saved.png',
          fullPage: true,
        })
        const closedTeam = (
          await (await applicant.request.get(`/api/v1/me/teams/${second}`)).json()
        ).data
        expect(closedTeam.lifecycle).toBe('ACTIVE')
        expect(closedTeam.memberCount).toBe(2)
        expect(closedTeam.recruitmentStatus).toBe('CLOSED')
        const retainedRoster = (
          await (await author.request.get(`/api/v1/me/teams/${second}/members`)).json()
        ).data
        expect(retainedRoster.items).toEqual(beforeCloseRoster.items)
        expect(retainedRoster.total).toBe(2)
        expect((await publicPage.request.get(`/api/v1/teams/${second}`)).status()).toBe(404)
        const publicTeams = (
          await (await publicPage.request.get(`/api/v1/competitions/${scopeId}/teams`)).json()
        ).data
        expect(publicTeams.items.some((item: { id: string }) => item.id === second)).toBe(false)
        const blockedKey = randomUUID(),
          blockedBody = {
            expectedRecruitmentVersion: beforeClose.team.recruitmentVersion,
            positionCode: beforeClose.positions.find(
              (p: { title: string }) => p.title === '设计协作',
            ).code,
            message: '已退出成员尝试新申请，关闭后必须拒绝（合成演示）',
            eligibilityAcknowledged: true,
          }
        const requestAfterClose = () =>
          invitee.request.post(`/api/v1/teams/${second}/applications`, {
            headers: { [inviteeCsrf.headerName]: inviteeCsrf.token, 'Idempotency-Key': blockedKey },
            data: blockedBody,
          })
        let blockedRequest = await requestAfterClose()
        if (blockedRequest.status() === 429) {
          const seconds = Number(blockedRequest.headers()['retry-after'])
          expect(seconds).toBeGreaterThan(0)
          expect(seconds).toBeLessThanOrEqual(60)
          await new Promise((resolve) => setTimeout(resolve, seconds * 1000))
          blockedRequest = await requestAfterClose()
        }
        expect(blockedRequest.status()).toBe(404)
        const closureNotices = (
          await (await author.request.get('/api/v1/notifications?size=50')).json()
        ).data.items
        expect(
          closureNotices.some(
            (n: { title: string; body: string }) =>
              n.title === '团队已关闭招募' && n.body.includes(`#${second}`),
          ),
        ).toBe(true)
        await applicant.getByRole('link', { name: '返回团队详情', exact: true }).click()
        await expect(applicant.getByText('招募已关闭', { exact: true })).toBeVisible()
        await openTeamMenu(applicant, '招募与成员')
        await openTeamMenu(applicant, '团队状态与交接')
        await expect(applicant.getByRole('link', { name: '发出邀请', exact: true })).toHaveCount(0)
        await expect(applicant.getByRole('link', { name: '关闭招募', exact: true })).toHaveCount(0)
        await expect(
          applicant.getByRole('link', { name: '发起队长转让', exact: true }),
        ).toBeVisible()
        await applicant.screenshot({
          path: 'test-results/recruitment-closure-team.png',
          fullPage: true,
        })
        await reviewer.page.goto(`/account/teams/${second}/close-recruitment`)
        await expect(
          reviewer.page.getByRole('heading', { name: '未找到可访问的资料', exact: true }),
        ).toBeVisible()
        await expect(reviewer.page.getByText(teamName, { exact: true })).toHaveCount(0)
        await expect(reviewer.page.locator('form')).toHaveCount(0)
      } finally {
        await inviteeContext.close()
      }
      // Restore the original captain, retain both active members, then dissolve through the UI.
      const backRoster = (
        await (await applicant.request.get(`/api/v1/me/teams/${second}/members`)).json()
      ).data
      const back = await postWithRetry(
        applicant,
        `/api/v1/me/teams/${second}/captain-transfers`,
        {
          expectedTeamVersion: backRoster.teamVersion,
          targetMembershipId: originalCaptain.membershipId,
          message: '自动化清理前反向交接',
        },
        applicantCsrf,
      )
      await postWithRetry(
        author,
        `/api/v1/me/captain-transfers/${back.id}/accept`,
        {
          expectedVersion: 1,
          expectedTeamVersion: backRoster.teamVersion,
          reason: '明确接受反向交接',
          confirmed: true,
        },
        csrf,
      )
      const endRoster = (
        await (await applicant.request.get(`/api/v1/me/teams/${second}/members`)).json()
      ).data
      expect(endRoster.total).toBe(2)
      await author.goto(`/account/teams/${second}`)
      await expect(
        author.getByText('当前将结束 2 人的有效成员关系（含队长）。', { exact: true }),
      ).toBeVisible()
      await expect(author.getByRole('button', { name: '解散团队', exact: true })).toBeDisabled()
      await author
        .getByLabel('解散原因', { exact: false })
        .fill('自动化多人解散演示，结束所有当前关系并保留历史（非真实合作）。')
      await author.getByRole('checkbox', { name: '确认解散并释放有效成员资格' }).check()
      await expect(author.getByRole('button', { name: '解散团队', exact: true })).toBeDisabled()
      await author.getByRole('checkbox', { name: '我了解此操作不能撤销，且不代表官方退赛' }).check()
      await author
        .getByRole('checkbox', { name: '我了解此操作不能撤销，且不代表官方退赛' })
        .press('Tab')
      await expect(author.getByRole('button', { name: '解散团队', exact: true })).toBeFocused()
      for (const width of [1280, 1440]) {
        await author.setViewportSize({ width, height: 1000 })
        expect(
          await author.evaluate(() => document.documentElement.scrollWidth <= innerWidth),
        ).toBe(true)
        await author.screenshot({
          path: `test-results/team-dissolution-${width}.png`,
          fullPage: true,
          animations: 'disabled',
        })
      }
      const ended = await clickWrite(author, `/api/v1/me/teams/${second}/dissolve`, '解散团队')
      expect(ended.lifecycle).toBe('DISSOLVED')
      await expect(author.getByRole('heading', { name: '解散记录', exact: true })).toBeVisible()
      await expect(author.locator('.team-dissolution-form')).toHaveCount(0)
      await author.screenshot({ path: 'test-results/team-dissolution-saved.png', fullPage: true })
      const endedTeam = (await (await author.request.get(`/api/v1/me/teams/${second}`)).json()).data
      expect(endedTeam.memberCount).toBe(0)
      await applicant.goto(`/account/team-memberships/${transferTarget.membershipId}`)
      await expect(
        applicant.getByRole('heading', { name: `团队 #${second} · 合作已结束`, exact: true }),
      ).toBeVisible()
      await expect(
        applicant.getByText('自动化多人解散演示，结束所有当前关系并保留历史（非真实合作）。', {
          exact: true,
        }),
      ).toBeVisible()
      await expect(applicant.locator('form')).toHaveCount(0)
      await applicant.screenshot({
        path: 'test-results/team-dissolution-member-history.png',
        fullPage: true,
      })
      expect((await applicant.request.get(`/api/v1/me/teams/${second}/members`)).status()).toBe(404)
      const notices = (await (await applicant.request.get('/api/v1/notifications?size=50')).json())
        .data.items
      expect(
        notices.some(
          (n: { title: string; body: string }) =>
            n.title === '团队已解散' && n.body.includes(`#${second}`),
        ),
      ).toBe(true)
    } finally {
      await applicantContext.close()
    }
    expect((await publicPage.request.get(`/api/v1/teams/${second}`)).status()).toBe(404)
    await publicPage.getByRole('button', { name: '重新读取招募', exact: true }).click()
    await expect(
      publicPage.getByRole('heading', { name: '该招募当前不可浏览', exact: true }),
    ).toBeVisible()
    await expect(publicContent).toHaveCount(0)
    await expect(publicPage.getByText(teamName, { exact: true })).toHaveCount(0)
    await publicPage.screenshot({
      path: 'test-results/public-recruitment-unavailable-desktop.png',
      fullPage: true,
      animations: 'disabled',
    })
    await publicPage.goto(`/competitions/${scopeId}/teams`)
    await expect(
      publicPage.getByRole('heading', { name: '当前暂无可浏览招募', exact: true }),
    ).toBeVisible()
    await expect(publicPage.getByRole('link', { name: teamName, exact: true })).toHaveCount(0)
    await publicPage.screenshot({
      path: 'test-results/public-recruitment-empty-desktop.png',
      fullPage: true,
      animations: 'disabled',
    })
    const afterEnding = await publicPage.request.get(`/api/v1/competitions/${scopeId}/teams`)
    expect(
      (await afterEnding.json()).data.items.some((item: { id: string }) => item.id === second),
    ).toBe(false)
    expect(
      (
        await author.request.get(
          `/api/v1/me/teams/${second}/recruitment-submissions/${resubmittedId}`,
        )
      ).status(),
    ).toBe(200)
  } finally {
    await closeReviewer(reviewer.context)
  }
})

test('captain explicitly completes station-side cooperation and retains private history', async ({
  browser,
}) => {
  test.setTimeout(150000)
  await startTeamQuotaWindow()
  await author.goto('/competitions/' + scopeId)
  await author.getByRole('link', { name: '创建私有团队', exact: true }).click()
  await author.getByLabel('团队名称', { exact: true }).fill('自动化合作完成团队（非真实）')
  await author.getByLabel('合作目标', { exact: true }).fill('仅验证站内结束，不代表实际参赛或获奖')
  await author.getByLabel('目标容量', { exact: false }).fill('3')
  const local = await author.evaluate(() => {
    const d = new Date(Date.now() + 86400000),
      pad = (n: number) => String(n).padStart(2, '0')
    return (
      d.getFullYear() +
      '-' +
      pad(d.getMonth() + 1) +
      '-' +
      pad(d.getDate()) +
      'T' +
      pad(d.getHours()) +
      ':' +
      pad(d.getMinutes())
    )
  })
  await author.getByLabel('招募截止时间', { exact: false }).fill(local)
  await author.getByRole('checkbox').check()
  const creating = author.waitForResponse(
    (r) =>
      r.request().method() === 'POST' &&
      new URL(r.url()).pathname === '/api/v1/competitions/' + scopeId + '/teams',
  )
  await author.getByRole('button', { name: '创建私有团队', exact: true }).click()
  const created = await creating
  expect(created.status()).toBe(200)
  const id = (await created.json()).data.id as string
  await author.goto('/account/teams/' + id)
  const before = (await (await author.request.get('/api/v1/me/teams/' + id)).json()).data
  const csrf = (await (await author.request.get('/api/v1/auth/csrf')).json()).data
  const closed = await author.request.post('/api/v1/me/teams/' + id + '/close-recruitment', {
    headers: { [csrf.headerName]: csrf.token, 'Idempotency-Key': randomUUID() },
    data: { expectedVersion: before.version, reason: '合成关闭后仍可完成验证' },
  })
  expect(closed.status()).toBe(200)
  await author.reload()
  await openTeamMenu(author, '团队状态与交接')
  await author.getByRole('link', { name: '标记站内合作完成', exact: true }).click()
  await expect(
    author.getByText('将结束当前 1 人的有效成员关系（含队长）。', { exact: true }),
  ).toBeVisible()
  const button = author.getByRole('button', { name: '确认结束站内合作', exact: true })
  await expect(button).toBeDisabled()
  const reason = '自动化结束说明（非真实）：<img src=x onerror=alert(1)>'
  await author.getByLabel('结束说明', { exact: false }).fill(reason)
  await author.getByRole('checkbox', { name: '确认结束上述全部成员关系并释放资格' }).check()
  await expect(button).toBeDisabled()
  await author
    .getByRole('checkbox', { name: '我了解标记不可撤销、说明的可见范围及官方证明限制' })
    .check()
  await author
    .getByRole('checkbox', { name: '我了解标记不可撤销、说明的可见范围及官方证明限制' })
    .press('Tab')
  await expect(button).toBeFocused()
  for (const width of [1280, 1440]) {
    await author.setViewportSize({ width, height: 1000 })
    expect(await author.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
      true,
    )
    await author.screenshot({
      path: 'test-results/completion-confirm-' + width + '.png',
      fullPage: true,
    })
  }
  const saving = author.waitForResponse(
    (r) =>
      r.request().method() === 'POST' &&
      new URL(r.url()).pathname === '/api/v1/me/teams/' + id + '/complete',
  )
  await button.click()
  const saved = await saving
  expect(saved.status()).toBe(200)
  expect((await saved.json()).data.lifecycle).toBe('COMPLETED')
  expect(saved.request().postDataJSON()).toEqual({
    expectedVersion: before.version + 1,
    reason,
    confirmed: true,
  })
  await expect(
    author.getByRole('heading', { name: '队长已标记站内合作完成', exact: true }),
  ).toBeVisible()
  await expect(author.locator('form')).toHaveCount(0)
  await expect(author.getByText(reason, { exact: true })).toBeVisible()
  await expect(author.locator('.team-content img')).toHaveCount(0)
  await author.screenshot({ path: 'test-results/completion-confirm-saved.png', fullPage: true })
  const history = (
    await (await author.request.get('/api/v1/me/team-memberships')).json()
  ).data.items.find((m: { teamId: string }) => m.teamId === id)
  expect(history.state).toBe('ENDED')
  await author.goto('/account/team-memberships/' + history.membershipId)
  await expect(author.getByText(reason, { exact: true })).toBeVisible()
  await expect(author.locator('form')).toHaveCount(0)
  const notices = (await (await author.request.get('/api/v1/notifications?size=50')).json()).data
    .items
  expect(
    notices.some(
      (n: { title: string; body: string }) =>
        n.title === '队长已标记站内合作完成' && n.body.includes('#' + id),
    ),
  ).toBe(true)
  const reviewer = await reviewerPage(browser)
  try {
    await reviewer.page.goto('/account/teams/' + id + '/complete')
    await expect(
      reviewer.page.getByRole('heading', { name: '未找到可访问的资料', exact: true }),
    ).toBeVisible()
    await expect(reviewer.page.getByText(reason, { exact: true })).toHaveCount(0)
  } finally {
    await closeReviewer(reviewer.context)
  }
  const after = (await (await author.request.get('/api/v1/me/teams/' + id)).json()).data
  expect(after).toMatchObject({
    lifecycle: 'COMPLETED',
    recruitmentStatus: 'CLOSED',
    memberCount: 0,
  })
})

test('multiple-member recruitment revision shows occupancy, blocks known shrink and still rejects stale writes', async ({
  browser,
}) => {
  test.setTimeout(180000)
  const reviewer = await reviewerPage(browser)
  const candidateContext = await browser.newContext({ viewport: { width: 1440, height: 1000 } })
  const candidate = await candidateContext.newPage()
  const memberContext = await browser.newContext({ viewport: { width: 1440, height: 1000 } })
  const member = await memberContext.newPage()
  const originalGoal = '已审目标（仅合成测试）',
    revisedGoal = '私有修订目标（非真实，未审不应公开）'
  const csrf = (await (await author.request.get('/api/v1/auth/csrf')).json()).data
  const reviewerCsrf = (await (await reviewer.page.request.get('/api/v1/auth/csrf')).json()).data
  const rateLimited = async <T extends { status(): number; headers(): Record<string, string> }>(
    send: () => Promise<T>,
  ): Promise<T> => {
    let response = await send()
    if (response.status() === 429) {
      const seconds = Number(response.headers()['retry-after'])
      expect(seconds).toBeGreaterThan(0)
      expect(seconds).toBeLessThanOrEqual(60)
      const info = test.info()
      info.annotations.push({
        type: 'rate-limit-wait',
        description: `${seconds} seconds, one bounded retry`,
      })
      await new Promise((resolve) => setTimeout(resolve, seconds * 1000))
      response = await send()
    }
    return response
  }
  const writeFromPage = async (
    page: Page,
    method: string,
    path: string,
    name: string,
    expectedStatus = 200,
  ) => {
    let original: { body: unknown; key: string | undefined } | undefined
    const response = await rateLimited(async () => {
      const pending = page.waitForResponse(
        (r) => r.request().method() === method && new URL(r.url()).pathname === path,
      )
      await page.getByRole('button', { name, exact: true }).click()
      const result = await pending,
        request = result.request()
      if (original) {
        expect(request.postDataJSON()).toEqual(original.body)
        expect(request.headers()['idempotency-key']).toBe(original.key)
      } else {
        original = { body: request.postDataJSON(), key: request.headers()['idempotency-key'] }
        expect(original.key).toBeTruthy()
      }
      return result
    })
    expect(response.status()).toBe(expectedStatus)
    return response
  }
  // Seed only through real APIs. Synthetic reviewer checks do not verify actual sources or eligibility.
  const post = async (
    page: Page,
    path: string,
    data: unknown,
    token = csrf,
    expectedStatus = 200,
  ) => {
    const key = randomUUID()
    const send = () =>
      page.request.post(path, {
        headers: { [token.headerName]: token.token, 'Idempotency-Key': key },
        data,
      })
    const response = await rateLimited(send)
    expect(response.status(), await response.text()).toBe(expectedStatus)
    return (await response.json()).data
  }
  const approveSynthetic = async (submissionId: string) => {
    const path = `/api/v1/admin/team-recruitment-submissions/${submissionId}`
    const claimed = await post(reviewer.page, path + '/claim', { expectedVersion: 1 }, reviewerCsrf)
    await post(
      reviewer.page,
      path + '/approve',
      {
        expectedVersion: claimed.reviewVersion,
        reason: '仅合成复审流程验证，不是官方或人工来源认证',
        checks: {
          sourceChecked: true,
          eligibilityChecked: true,
          positionsChecked: true,
          contentSafetyChecked: true,
        },
      },
      reviewerCsrf,
    )
  }
  try {
    const source = (await (await publicPage.request.get(`/api/v1/competitions/${scopeId}`)).json())
      .data
    const content = {
      expectedCompetitionRevisionId: Number(source.revisionId),
      name: `自动化已审修订-${randomUUID()}（非真实）`,
      goal: originalGoal,
      capacity: 3,
      recruitmentDeadline: new Date(Date.now() + 86400000).toISOString(),
      eligibilityAcknowledged: true,
    }
    const created = await post(author, `/api/v1/competitions/${scopeId}/teams`, content)
    const id = created.id as string,
      path = `/api/v1/me/teams/${id}`
    const draftKey = randomUUID()
    const draftSave = await rateLimited(() =>
      author.request.put(path + '/recruitment-draft', {
        headers: { [csrf.headerName]: csrf.token, 'Idempotency-Key': draftKey },
        data: {
          expectedVersion: 1,
          content,
          cooperationMode: 'ONLINE',
          captainPositionCode: 'DEV',
          positions: [{ code: 'DEV', title: '合成协作岗位', targetCount: 3, skills: [] }],
        },
      }),
    )
    expect(draftSave.status(), await draftSave.text()).toBe(200)
    const first = await post(author, path + '/recruitment-submissions', {
      expectedVersion: 2,
      eligibilityAcknowledged: true,
    })
    await approveSynthetic(first.id)
    const initialToken = (await (await candidate.request.get(site + '/api/v1/auth/csrf')).json())
      .data
    const email = `snapshot-${randomUUID()}@example.test`,
      password = `Snapshot-${randomUUID()}`
    await post(
      candidate,
      site + '/api/v1/auth/register',
      { email, password, nickname: '自动化旧申请测试者', ageBand: 'ADULT' },
      initialToken,
      201,
    )
    await post(candidate, site + '/api/v1/auth/login', { email, password }, initialToken)
    const candidateCsrf = (await (await candidate.request.get(site + '/api/v1/auth/csrf')).json())
      .data
    const application = await post(
      candidate,
      site + '/api/v1/teams/' + id + '/applications',
      {
        expectedRecruitmentVersion: 3,
        positionCode: 'DEV',
        message: '合成旧版申请，不能自动沿用新版',
        eligibilityAcknowledged: true,
      },
      candidateCsrf,
    )
    const applicationPath = `/account/teams/${id}/applications/${application.id}`
    await author.goto(applicationPath)
    await expect(author.locator('.approval-form')).toBeVisible()
    await author.goto(`/account/teams/${id}/applications?status=PENDING`)
    await expect(author.getByText('待处理意向', { exact: true })).toBeVisible()
    await expect(author.getByText('合成旧版申请，不能自动沿用新版', { exact: true })).toHaveCount(0)
    // A second real session joins before the captain opens a revision. No mock membership writes.
    const memberInitial = (await (await member.request.get(site + '/api/v1/auth/csrf')).json()).data
    const memberEmail = `multi-revision-${randomUUID()}@example.test`,
      memberPassword = `Multi-${randomUUID()}`
    await post(
      member,
      site + '/api/v1/auth/register',
      {
        email: memberEmail,
        password: memberPassword,
        nickname: '合成多人修订成员',
        ageBand: 'ADULT',
      },
      memberInitial,
      201,
    )
    await post(
      member,
      site + '/api/v1/auth/login',
      { email: memberEmail, password: memberPassword },
      memberInitial,
    )
    const memberCsrf = (await (await member.request.get(site + '/api/v1/auth/csrf')).json()).data
    const memberRequest = await post(
      member,
      site + '/api/v1/teams/' + id + '/applications',
      {
        expectedRecruitmentVersion: 3,
        positionCode: 'DEV',
        message: '合成成员加入后保留岗位',
        eligibilityAcknowledged: true,
      },
      memberCsrf,
    )
    await post(author, path + '/applications/' + memberRequest.id + '/approve', {
      expectedVersion: 1,
      reason: '合成多人修订入队',
      eligibilityAcknowledged: true,
    })
    const roster = (await (await author.request.get(path + '/members')).json()).data
    expect(roster.items).toHaveLength(2)
    expect((await (await author.request.get(path)).json()).data.memberCount).toBe(2)
    await member.goto(`/account/teams/${id}/recruitment`)
    await expect(
      member.getByRole('heading', { name: '未找到可访问的资料', exact: true }),
    ).toBeVisible()
    await expect(member.locator('form')).toHaveCount(0)
    await author.goto('/account/teams/' + id)
    await openTeamMenu(author, '招募与成员')
    await author.getByRole('link', { name: '开启招募修订', exact: true }).click({ timeout: 10000 })
    const button = author.getByRole('button', { name: '开启私有修订', exact: true })
    await expect(button).toBeDisabled()
    await expect(
      author.getByText('提交复审后，旧招募暂停公开和新入队', { exact: false }),
    ).toBeVisible()
    await author
      .getByRole('checkbox', { name: '我已了解复审暂停时点和修改限制，确认开启私有修订' })
      .check({ timeout: 10000 })
    await author.getByRole('checkbox').press('Tab')
    await expect(button).toBeFocused()
    for (const width of [1280, 1440]) {
      await author.setViewportSize({ width, height: 1000 })
      expect(await author.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
        true,
      )
      await author.screenshot({
        path: `test-results/recruitment-revision-${width}.png`,
        fullPage: true,
      })
    }
    const begun = await writeFromPage(
      author,
      'POST',
      path + '/recruitment-draft/revise',
      '开启私有修订',
    )
    expect(begun.request().postDataJSON()).toEqual({ expectedVersion: 5 })
    await expect(
      author.getByText('私有招募修订已开启。提交复审前不会替换原已审公开内容。', { exact: true }),
    ).toBeVisible()
    await expect(author.locator('.revision-begin-form')).toHaveCount(0)
    expect(
      (await (await author.request.get(path + '/applications/' + application.id)).json()).data
        .recruitmentCurrent,
    ).toBe(true)
    expect(
      (await (await publicPage.request.get('/api/v1/teams/' + id)).json()).data.team.goal,
    ).toBe(originalGoal)
    await author.getByRole('link', { name: '编辑私有工作稿', exact: true }).click()
    await author.getByLabel('合作目标', { exact: true }).fill(revisedGoal, { timeout: 10000 })
    await expect(
      author.getByText('各岗位占用由服务器在保存时重新核对', { exact: false }),
    ).toBeVisible()
    await expect(author.locator('#DEV-occupancy')).toHaveText('读取时已占 2 人')
    await expect(author.locator('#DEV-target')).toHaveAttribute('min', '2')
    // A known occupied shrink is stopped locally, even if native form constraints are bypassed.
    await author.getByLabel('团队容量（含队长）', { exact: true }).fill('2')
    await author.locator('#DEV-target').fill('1')
    await author.getByRole('button', { name: '添加岗位', exact: true }).click()
    await author
      .locator('.position-editor')
      .last()
      .getByLabel('岗位名称', { exact: true })
      .fill('合成空岗')
    await expect(author.locator('.position-editor').last().getByRole('radio')).toBeDisabled()
    await author
      .getByRole('checkbox', {
        name: '我已核对资格、岗位人数和队长主岗位，参赛资格仍须向主办方确认',
      })
      .check()
    const writes: string[] = []
    const observeWrites = (request: import('@playwright/test').Request) => {
      if (
        request.method() === 'PUT' &&
        new URL(request.url()).pathname === path + '/recruitment-draft'
      )
        writes.push(request.url())
    }
    author.on('request', observeWrites)
    await author
      .locator('form.team-form')
      .evaluate((form) =>
        form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true })),
      )
    await expect(
      author.getByText('岗位“合成协作岗位”目标人数不能低于读取时已占的 2 人。', { exact: true }),
    ).toBeVisible()
    expect(writes).toHaveLength(0)
    author.off('request', observeWrites)
    await author.screenshot({
      path: 'test-results/recruitment-occupancy-local-deficit.png',
      fullPage: true,
    })
    // Another real write updates the server version after the page has read its counts.
    const latestDraft = (await (await author.request.get(path + '/recruitment-draft')).json()).data
    const otherSaveKey = randomUUID()
    const otherSave = await rateLimited(() =>
      author.request.put(path + '/recruitment-draft', {
        headers: { [csrf.headerName]: csrf.token, 'Idempotency-Key': otherSaveKey },
        data: {
          expectedVersion: latestDraft.team.version,
          content,
          cooperationMode: 'ONLINE',
          captainPositionCode: 'DEV',
          positions: [{ code: 'DEV', title: '合成协作岗位', targetCount: 3, skills: [] }],
        },
      }),
    )
    expect(otherSave.status(), await otherSave.text()).toBe(200)
    await author.getByLabel('团队容量（含队长）', { exact: true }).fill('3')
    await author.locator('#DEV-target').fill('2')
    await writeFromPage(author, 'PUT', path + '/recruitment-draft', '保存私有招募草稿', 409)
    await expect(author.getByText('团队状态或版本已变化', { exact: true })).toBeVisible()
    await expect(author.getByLabel('合作目标', { exact: true })).toHaveValue(revisedGoal)
    expect((await (await author.request.get(path + '/members')).json()).data.items).toEqual(
      roster.items,
    )
    await author.screenshot({
      path: 'test-results/multi-member-recruitment-conflict.png',
      fullPage: true,
    })
    await author.getByRole('button', { name: '重新读取草稿', exact: true }).click()
    await author.getByRole('button', { name: '确认丢弃并重新读取', exact: true }).click()
    await expect(author.locator('.position-editor')).toHaveCount(1)
    await expect(author.locator('#DEV-target')).toHaveValue('3')
    await expect(author.locator('#DEV-occupancy')).toHaveText('读取时已占 2 人')
    await expect(author.getByLabel('合作目标', { exact: true })).toHaveValue(originalGoal)
    await author.getByLabel('合作目标', { exact: true }).fill(revisedGoal)
    await author
      .getByRole('checkbox', {
        name: '我已核对资格、岗位人数和队长主岗位，参赛资格仍须向主办方确认',
      })
      .check()
    const savedRevision = await writeFromPage(
      author,
      'PUT',
      path + '/recruitment-draft',
      '保存私有招募草稿',
    )
    for (const position of savedRevision.request().postDataJSON().positions) {
      expect(position).not.toHaveProperty('memberCount')
      expect(position).not.toHaveProperty('id')
    }
    await expect(
      author.getByText('私有招募草稿已保存，公开内容以审核状态为准。', { exact: true }),
    ).toBeVisible()
    expect(
      (await (await publicPage.request.get('/api/v1/teams/' + id)).json()).data.team.goal,
    ).toBe(originalGoal)
    for (const width of [1280, 1440]) {
      await author.setViewportSize({ width, height: 1000 })
      expect(await author.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
        true,
      )
      await author.screenshot({
        path: `test-results/recruitment-occupancy-editor-${width}.png`,
        fullPage: true,
      })
    }
    await openTeamMenu(author, '核对赛事来源、岗位变动和已有提交')
    await author.getByRole('link', { name: '查看招募提交记录', exact: true }).click()
    await expect(author.getByText('撤回或驳回不恢复旧版', { exact: false })).toBeVisible()
    const submitFromPage = async () => {
      await author
        .getByRole('checkbox', { name: '我已核对已保存草稿及参赛资格，确认提交待处理' })
        .check({ timeout: 10000 })
      const response = await writeFromPage(
        author,
        'POST',
        path + '/recruitment-submissions',
        '提交招募待处理',
      )
      return (await response.json()).data.id as string
    }
    const withdrawnRevision = await submitFromPage()
    expect((await publicPage.request.get('/api/v1/teams/' + id)).status()).toBe(404)
    await author.getByLabel('撤回原因', { exact: false }).fill('合成撤回验证：不应恢复旧公开')
    await author.getByRole('checkbox', { name: '确认撤回本次待处理招募' }).check()
    await writeFromPage(
      author,
      'POST',
      path + '/recruitment-submissions/' + withdrawnRevision + '/withdraw',
      '撤回招募',
    )
    await expect(author.getByRole('button', { name: '提交招募待处理', exact: true })).toBeVisible()
    expect((await publicPage.request.get('/api/v1/teams/' + id)).status()).toBe(404)
    const latest = await submitFromPage()
    await expect(author.getByRole('button', { name: '撤回招募', exact: true })).toBeVisible()
    await expect(author.locator('[aria-label="正在读取资料"]')).toHaveCount(0)
    await author.screenshot({
      path: 'test-results/recruitment-revision-pending.png',
      fullPage: true,
    })
    await approveSynthetic(latest)
    expect((await (await author.request.get(path + '/members')).json()).data.items).toEqual(
      roster.items,
    )
    const published = await publicPage.request.get('/api/v1/teams/' + id)
    expect(published.status()).toBe(200)
    expect((await published.json()).data.team.goal).toBe(revisedGoal)
    await publicPage.goto('/teams/' + id)
    await expect(publicPage.getByText(revisedGoal, { exact: true })).toBeVisible()
    await publicPage.screenshot({
      path: 'test-results/recruitment-revision-approved.png',
      fullPage: true,
    })
    await author.goto(applicationPath)
    await expect(
      author.getByText('原申请对应的招募当前不可用于入队', { exact: false }),
    ).toBeVisible()
    await expect(author.locator('.approval-form')).toHaveCount(0)
    await expect(author.locator('.rejection-form')).toBeVisible()
    for (const width of [1280, 1440]) {
      await author.setViewportSize({ width, height: 1000 })
      expect(await author.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
        true,
      )
      await author.screenshot({
        path: `test-results/application-snapshot-captain-${width}.png`,
        fullPage: true,
      })
    }
    const oldRequest = (
      await (
        await candidate.request.get(site + '/api/v1/me/team-applications/' + application.id)
      ).json()
    ).data
    expect(oldRequest).toMatchObject({
      state: 'PENDING',
      recruitmentVersion: 3,
      recruitmentAvailable: true,
      recruitmentCurrent: false,
    })
    await candidate.goto('/account/team-applications/' + application.id)
    await expect(
      candidate.getByText('原申请对应的招募当前不可用于入队', { exact: false }),
    ).toBeVisible()
    await expect(
      candidate.getByRole('link', { name: '查看当前招募（不代表当前可入队）', exact: true }),
    ).toBeVisible()
    await expect(candidate.getByRole('button', { name: '确认撤回申请', exact: true })).toBeVisible()
    await candidate.screenshot({
      path: 'test-results/application-snapshot-owner.png',
      fullPage: true,
    })
    // The real collection filters before pagination; URL state survives navigation and reload.
    await candidate.goto('/account/team-applications')
    const applyFilter = async (value: string) => {
      await candidate.getByLabel('申请记录范围', { exact: true }).selectOption(value)
      const reading = candidate.waitForResponse((r) => {
        const url = new URL(r.url())
        return (
          r.request().method() === 'GET' &&
          url.pathname === '/api/v1/me/team-applications' &&
          (url.searchParams.get('status') ?? 'ALL') === value
        )
      })
      await candidate.getByRole('button', { name: '应用筛选', exact: true }).click()
      const response = await reading
      expect(response.status()).toBe(200)
      return (await response.json()).data
    }
    expect((await applyFilter('PENDING')).total).toBe(1)
    await candidate.reload()
    await expect(candidate.getByLabel('申请记录范围', { exact: true })).toHaveValue('PENDING')
    await expect(candidate.getByText('已应用：待处理（含截止已过）', { exact: true })).toBeVisible()
    expect((await applyFilter('OVERDUE')).total).toBe(0)
    await expect(
      candidate.getByRole('heading', { name: '没有符合条件的申请', exact: true }),
    ).toBeVisible()
    await candidate.screenshot({
      path: 'test-results/application-filter-empty.png',
      fullPage: true,
    })
    await candidate.goBack()
    await expect(candidate.getByLabel('申请记录范围', { exact: true })).toHaveValue('PENDING')
    await candidate.getByRole('button', { name: '重置条件', exact: true }).click()
    await expect(candidate).toHaveURL(/\/account\/team-applications$/)
    await candidate
      .getByRole('link', { name: `申请 #${application.id} · DEV`, exact: true })
      .click()
    await candidate
      .getByLabel('撤回原因', { exact: true })
      .fill('合成筛选验证：结束旧意向，历史应进入已结案')
    await candidate.getByRole('checkbox', { name: '确认撤回这份申请意向' }).check()
    await writeFromPage(
      candidate,
      'POST',
      `/api/v1/me/team-applications/${application.id}/withdraw`,
      '确认撤回申请',
    )
    await expect(candidate.getByRole('heading', { name: '撤回记录', exact: true })).toBeVisible()
    await candidate.goto('/account/team-applications?status=CLOSED&page=2')
    await expect(
      candidate.getByRole('heading', { name: '没有符合条件的申请', exact: true }),
    ).toBeVisible()
    await expect(candidate.getByText('第2页 · 共1条', { exact: true })).toBeVisible()
    await candidate.getByRole('button', { name: '上一页', exact: true }).click()
    await expect(candidate).toHaveURL(/\/account\/team-applications\?status=CLOSED$/)
    await expect(candidate.getByText('已撤回', { exact: true })).toBeVisible()
    for (const width of [1280, 1440]) {
      await candidate.setViewportSize({ width, height: 1000 })
      expect(
        await candidate.evaluate(() => document.documentElement.scrollWidth <= innerWidth),
      ).toBe(true)
      await candidate.screenshot({
        path: `test-results/application-filter-${width}.png`,
        fullPage: true,
      })
    }
    for (const value of ['PENDING', 'OVERDUE']) {
      const result = await candidate.request.get(
        site + '/api/v1/me/team-applications?status=' + value,
      )
      expect(result.status()).toBe(200)
      expect((await result.json()).data.total).toBe(0)
    }
    await author.goto(`/account/teams/${id}/applications`)
    const filterCaptainApplications = async (value: string) => {
      await author.getByLabel('本队申请记录范围', { exact: true }).selectOption(value)
      const reading = author.waitForResponse((r) => {
        const url = new URL(r.url())
        return (
          r.request().method() === 'GET' &&
          url.pathname === path + '/applications' &&
          (url.searchParams.get('status') ?? 'ALL') === value
        )
      })
      await author.getByRole('button', { name: '应用筛选', exact: true }).click()
      const response = await reading
      expect(response.status()).toBe(200)
      return (await response.json()).data
    }
    expect((await filterCaptainApplications('CLOSED')).total).toBe(2)
    await author.reload()
    await expect(author.getByLabel('本队申请记录范围', { exact: true })).toHaveValue('CLOSED')
    await expect(author.getByText('已撤回', { exact: true })).toBeVisible()
    expect((await filterCaptainApplications('OVERDUE')).total).toBe(0)
    await expect(
      author.getByRole('heading', { name: '没有符合条件的申请', exact: true }),
    ).toBeVisible()
    await author.screenshot({
      path: 'test-results/captain-application-filter-empty.png',
      fullPage: true,
    })
    await author.goBack()
    await expect(author.getByLabel('本队申请记录范围', { exact: true })).toHaveValue('CLOSED')
    await author.goto(`/account/teams/${id}/applications?status=CLOSED&page=2`)
    await expect(author.getByText('第2页 · 共2条', { exact: true })).toBeVisible()
    await expect(
      author.getByRole('heading', { name: '没有符合条件的申请', exact: true }),
    ).toBeVisible()
    await author.getByRole('button', { name: '上一页', exact: true }).click()
    await expect(author).toHaveURL(new RegExp(`/account/teams/${id}/applications\\?status=CLOSED$`))
    await expect(author.getByText('已撤回', { exact: true })).toBeVisible()
    for (const width of [1280, 1440]) {
      await author.setViewportSize({ width, height: 1000 })
      expect(await author.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
        true,
      )
      await author.screenshot({
        path: `test-results/captain-application-filter-${width}.png`,
        fullPage: true,
      })
    }
    await author.getByRole('button', { name: '重置条件', exact: true }).click()
    await expect(author).toHaveURL(new RegExp(`/account/teams/${id}/applications$`))
    await reviewer.page.goto(`/account/teams/${id}/applications?status=CLOSED`)
    await expect(
      reviewer.page.getByRole('heading', { name: '未找到可访问的资料', exact: true }),
    ).toBeVisible()
    await expect(reviewer.page.locator('ol')).toHaveCount(0)
    await reviewer.page.goto('/account/teams/' + id + '/recruitment/revise')
    await expect(
      reviewer.page.getByRole('heading', { name: '未找到可访问的资料', exact: true }),
    ).toBeVisible()
    await expect(reviewer.page.getByText(content.name, { exact: true })).toHaveCount(0)
    const current = (await (await author.request.get(path)).json()).data
    await post(author, path + '/complete', {
      expectedVersion: current.version,
      reason: '合成测试结束，释放成员资格',
      confirmed: true,
    })
  } finally {
    await memberContext.close()
    await candidateContext.close()
    await closeReviewer(reviewer.context)
  }
})
