import { test, expect, type Page } from '@playwright/test'
import { evidenceFixture } from './helpers/evidence-review'
import { freshMinute, write, account } from './helpers/experience-source'
import { localReviewer, closeLocalReviewer } from './helpers/local-reviewer'
test.use({ trace: 'off', actionTimeout: 20000 })
const consent = '我已核对核验摘要公开范围，确认本次设置'
async function capture(page: Page, name: string) {
  for (const width of [1280, 1440]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({
      path: `output/playwright/verification-${name}-${width}.png`,
      fullPage: true,
    })
  }
}
test('real reviewed version needs independent preparation and explicit publication, preserves exact retry and closes privately', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(360000)
  await freshMinute()
  const f = await evidenceFixture(context)
  const r = await write(context, `/me/experiences/${f.id}/revisions/1/evidence-reviews`, {
    awardId: null,
    fileIds: [f.file],
    policyVersion: 'EVIDENCE_REVIEW_V1',
    consentAccepted: true,
  })
  const reviewer = await localReviewer(browser)
  try {
    await write(reviewer.context, `/admin/evidence-review-tasks/${r.requestId}/claim`, {
      expectedRequestVersion: 1,
    })
    await write(reviewer.context, `/admin/evidence-review-tasks/${r.requestId}/decision`, {
      expectedRequestVersion: 2,
      decision: 'APPROVED',
      note: '合成私有审核说明不得公开',
    })
  } finally {
    await closeLocalReviewer(reviewer.context)
  }
  await freshMinute()
  await write(context, `/me/experiences/${f.id}/publication-settings`, {
    expectedVersion: 0,
    expectedContentVersion: 1,
    enabled: true,
    fields: ['ROLE'],
    policyVersion: 'RESUME_PUBLICATION_V1',
    consentAccepted: true,
  })
  const profile = await write(context, '/me/resume-publication', {
    expectedVersion: 0,
    publicName: '合成核验摘要展示',
    enabled: true,
    policyVersion: 'PUBLIC_RESUME_V1',
    consentAccepted: true,
  })
  await page.goto(`/account/experiences/${f.id}/verification-publication`)
  await expect(page.getByText('未授权核验摘要公开', { exact: true })).toBeVisible()
  await page.getByRole('checkbox', { name: '允许发布当前版本的核验摘要', exact: true }).check()
  await page.getByRole('checkbox', { name: consent, exact: true }).check()
  const attempts: { key: string | undefined; body: unknown }[] = []
  await page.route(`**/api/v1/me/experiences/${f.id}/verification-settings`, async (route) => {
    if (route.request().method() !== 'POST') return route.continue()
    const response = await route.fetch()
    expect(response.status()).toBe(200)
    attempts.push({
      key: route.request().headers()['idempotency-key'],
      body: route.request().postDataJSON(),
    })
    if (attempts.length === 1) return route.abort('failed')
    return route.fulfill({ response })
  })
  await page.getByRole('button', { name: '保存核验摘要准备', exact: true }).click()
  await expect(page.getByText(/结果尚未确认/)).toBeVisible()
  await page.getByRole('button', { name: '重试原请求', exact: true }).click()
  await expect(page.getByText(/核验摘要设置回执已确认/)).toBeVisible()
  expect(attempts).toHaveLength(2)
  expect(attempts[1]).toEqual(attempts[0])
  await page.unrouteAll({ behavior: 'wait' })
  const guest = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
  try {
    const visitor = await guest.newPage()
    await visitor.goto(`/resumes/${profile.publicId}`)
    await expect(visitor.getByText(/当前没有可展示的公开经历/)).toBeVisible()
    await page.getByRole('button', { name: '重新读取核验摘要设置', exact: true }).click()
    await expect(page.getByText('核验摘要准备完成，仍须确认发布', { exact: true })).toBeVisible()
    await capture(page, 'prepare')
    await freshMinute()
    await page.getByRole('link', { name: '前往确认发布', exact: true }).click()
    await page
      .getByRole('checkbox', { name: '我已核对当前版本、字段和操作范围', exact: true })
      .check()
    const req = page.waitForRequest(
      (r) => r.method() === 'POST' && r.url().endsWith('/publication'),
    )
    await page.getByRole('button', { name: '确认发布此版本', exact: true }).click()
    expect((await req).postDataJSON().expectedVerificationSettingsVersion).toBe(1)
    await expect(page.getByText(/发布回执已确认/)).toBeVisible()
    await visitor.reload()
    await expect(visitor.getByText('本版本所选材料经平台审核', { exact: true })).toBeVisible()
    await expect(visitor.getByText(/不代表主办方确认、官方报名或所有自述均属实/)).toBeVisible()
    for (const secret of [f.file, r.requestId, '合成私有审核说明不得公开', 'synthetic.png'])
      expect(await visitor.content()).not.toContain(secret)
    await capture(visitor, 'visitor')
    await page.goto(`/account/experiences/${f.id}/verification-publication`)
    await page.getByRole('checkbox', { name: '允许发布当前版本的核验摘要', exact: true }).uncheck()
    await page.getByRole('checkbox', { name: consent, exact: true }).check()
    await page.getByRole('button', { name: '保存核验摘要准备', exact: true }).click()
    await expect(page.getByText(/核验摘要设置回执已确认/)).toBeVisible()
    await visitor.reload()
    await expect(visitor.getByText(/当前没有可展示的公开经历/)).toBeVisible()
  } finally {
    await guest.close()
  }
})
test('missing approval cannot be prepared, owner-only page denies another user', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(180000)
  await freshMinute()
  const f = await evidenceFixture(context)
  await page.goto(`/account/experiences/${f.id}/verification-publication`)
  await page.getByRole('checkbox', { name: '允许发布当前版本的核验摘要', exact: true }).check()
  await page.getByRole('checkbox', { name: consent, exact: true }).check()
  await page.getByRole('button', { name: '保存核验摘要准备', exact: true }).click()
  await expect(page.getByText(/当前版本没有可公开的整条经历的有效通过结论/)).toBeVisible()
  await capture(page, 'unavailable')
  const other = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
  try {
    await account(other)
    const p = await other.newPage()
    await p.goto(`/account/experiences/${f.id}/verification-publication`)
    await expect(p.getByText('未找到可访问的资料', { exact: true })).toBeVisible()
    expect(await p.content()).not.toContain('合成审核经历（非真实）')
  } finally {
    await other.close()
  }
})
