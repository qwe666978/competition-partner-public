import { test, expect, type Page, type BrowserContext } from '@playwright/test'
import { account, write, freshMinute } from './helpers/experience-source'
import { localReviewer, closeLocalReviewer } from './helpers/local-reviewer'
import { syntheticPng } from './helpers/evidence-review'
import { randomUUID } from 'node:crypto'
test.use({ trace: 'off', actionTimeout: 20000 })
const consent = '我已核对逐项范围，确认替换本次奖项核验选择'
async function capture(page: Page, name: string) {
  for (const width of [1280, 1440]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({
      path: `output/playwright/award-verification-${name}-${width}.png`,
      fullPage: true,
    })
  }
}
async function create(c: BrowserContext) {
  await account(c)
  return await write(
    c,
    '/me/experiences',
    {
      title: '合成逐项审核经历（非真实）',
      categoryCode: 'TECHNOLOGY',
      roleText: '合成角色',
      resultText: '私有成果',
      startDate: null,
      endDate: null,
    },
    'POST',
    201,
  )
}
async function fields(c: BrowserContext, id: string, v: number, show: boolean) {
  await write(c, `/me/experiences/${id}/publication-settings`, {
    expectedVersion: v,
    expectedContentVersion: 3,
    enabled: true,
    fields: show ? ['AWARDS'] : [],
    policyVersion: 'RESUME_PUBLICATION_V1',
    consentAccepted: true,
  })
}
async function publish(page: Page, id: string) {
  await page.goto(`/account/experiences/${id}/publish`)
  await page.getByLabel('本次操作').selectOption('publish')
  await page
    .getByRole('checkbox', { name: '我已核对当前版本、字段和操作范围', exact: true })
    .check()
  const req = page.waitForRequest((r) => r.method() === 'POST' && r.url().endsWith('/publication'))
  await page.getByRole('button', { name: '确认发布此版本', exact: true }).click()
  await expect(page.getByText(/发布回执已确认/)).toBeVisible()
  return (await req).postDataJSON()
}
test('real per-award consent, lost receipt retry, publication, awards field gating and explicit clearing', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(420000)
  await freshMinute()
  const e = await create(context)
  const a = await write(context, `/me/experiences/${e.id}/awards`, {
    expectedVersion: 1,
    name: '合成奖项A',
    levelText: '自述非官方',
  })
  const b = await write(context, `/me/experiences/${e.id}/awards`, {
    expectedVersion: 2,
    name: '合成奖项B',
    levelText: '自述非官方',
  })
  const award = a.awards[0].awardId as string,
    csrf = (await (await context.request.get('/api/v1/auth/csrf')).json()).data
  const upload = await context.request.post(`/api/v1/me/experiences/${e.id}/revisions/3/evidence`, {
    headers: { [csrf.headerName]: csrf.token, 'Idempotency-Key': randomUUID() },
    multipart: {
      metadata: {
        name: 'metadata.json',
        mimeType: 'application/json',
        buffer: Buffer.from(JSON.stringify({ awardId: award })),
      },
      file: { name: 'synthetic-award.png', mimeType: 'image/png', buffer: syntheticPng },
    },
  })
  expect(upload.status()).toBe(200)
  const file = (await upload.json()).data.id
  const r = await write(context, `/me/experiences/${e.id}/revisions/3/evidence-reviews`, {
    awardId: award,
    fileIds: [file],
    policyVersion: 'EVIDENCE_REVIEW_V1',
    consentAccepted: true,
  })
  await freshMinute()
  const reviewer = await localReviewer(browser)
  try {
    await write(reviewer.context, `/admin/evidence-review-tasks/${r.requestId}/claim`, {
      expectedRequestVersion: 1,
    })
    await write(reviewer.context, `/admin/evidence-review-tasks/${r.requestId}/decision`, {
      expectedRequestVersion: 2,
      decision: 'APPROVED',
      note: '合成奖项私有说明不得公开',
    })
  } finally {
    await closeLocalReviewer(reviewer.context)
  }
  await fields(context, e.id, 0, true)
  const profile = await write(context, '/me/resume-publication', {
    expectedVersion: 0,
    publicName: '合成奖项公开名',
    enabled: true,
    policyVersion: 'PUBLIC_RESUME_V1',
    consentAccepted: true,
  })
  await freshMinute()
  await page.goto(`/account/experiences/${e.id}/award-verification-publication`)
  await expect(
    page.getByRole('checkbox', { name: '允许公开奖项核验摘要：合成奖项A', exact: true }),
  ).not.toBeChecked()
  await page.getByRole('checkbox', { name: '允许公开奖项核验摘要：合成奖项A', exact: true }).check()
  await page.getByRole('checkbox', { name: consent, exact: true }).check()
  const attempts: { key: string | undefined; body: unknown }[] = []
  await page.route(
    `**/api/v1/me/experiences/${e.id}/award-verification-settings`,
    async (route) => {
      if (route.request().method() !== 'POST') return route.continue()
      const response = await route.fetch()
      expect(response.status()).toBe(200)
      attempts.push({
        key: route.request().headers()['idempotency-key'],
        body: route.request().postDataJSON(),
      })
      if (attempts.length === 1) return route.abort('failed')
      return route.fulfill({ response })
    },
  )
  await page.getByRole('button', { name: '保存奖项核验准备', exact: true }).click()
  await expect(page.getByText(/结果尚未确认/)).toBeVisible()
  await page.getByRole('button', { name: '重试原请求', exact: true }).click()
  await expect(page.getByText(/奖项核验设置回执已确认/)).toBeVisible()
  expect(attempts).toHaveLength(2)
  expect(attempts[1]).toEqual(attempts[0])
  await page.unrouteAll({ behavior: 'wait' })
  const guest = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
  try {
    const visitor = await guest.newPage()
    await visitor.goto(`/resumes/${profile.publicId}`)
    await expect(visitor.getByText(/当前没有可展示的公开经历/)).toBeVisible()
    await page.getByRole('button', { name: '重新读取奖项核验选择', exact: true }).click()
    await expect(
      page.getByRole('heading', { name: '内容第 3 版的奖项', exact: true }),
    ).toBeVisible()
    await capture(page, 'selection')
    expect((await publish(page, e.id)).expectedAwardVerificationSettingsVersion).toBe(1)
    await visitor.reload()
    await expect(visitor.getByText('本版本该奖项所选材料经平台审核', { exact: true })).toHaveCount(
      1,
    )
    const rows = visitor.locator('.publication-awards > li')
    await expect(rows).toHaveCount(2)
    await expect(rows.nth(0)).toContainText('本版本该奖项')
    await expect(rows.nth(1)).not.toContainText('本版本该奖项')
    await capture(visitor, 'visitor')
    for (const secret of [
      award,
      b.awards[1].awardId,
      file,
      r.requestId,
      '合成奖项私有说明不得公开',
    ])
      expect(await visitor.content()).not.toContain(secret)
    await fields(context, e.id, 1, false)
    await publish(page, e.id)
    await visitor.reload()
    await expect(visitor.locator('.publication-awards')).toHaveCount(0)
    await freshMinute()
    await fields(context, e.id, 2, true)
    await publish(page, e.id)
    await page.goto(`/account/experiences/${e.id}/award-verification-publication`)
    await page.getByRole('button', { name: '清空选择', exact: true }).click()
    await page.getByRole('checkbox', { name: consent, exact: true }).check()
    await page.getByRole('button', { name: '保存奖项核验准备', exact: true }).click()
    await expect(page.getByText(/选择 0 项/)).toBeVisible()
    await visitor.reload()
    await expect(visitor.getByText(/当前没有可展示的公开经历/)).toBeVisible()
    expect((await publish(page, e.id)).expectedAwardVerificationSettingsVersion).toBe(2)
    await visitor.reload()
    await expect(visitor.locator('.publication-awards > li')).toHaveCount(2)
    await expect(visitor.getByText('本版本该奖项所选材料经平台审核', { exact: true })).toHaveCount(
      0,
    )
  } finally {
    await guest.close()
  }
})
test('empty list, unreviewed award rejection and cross-account page isolation', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(180000)
  await freshMinute()
  const e = await create(context)
  await page.goto(`/account/experiences/${e.id}/award-verification-publication`)
  await expect(page.getByText(/当前版本没有奖项/)).toBeVisible()
  await capture(page, 'empty')
  await write(context, `/me/experiences/${e.id}/awards`, {
    expectedVersion: 1,
    name: '合成未审奖项',
    levelText: '',
  })
  await page.getByRole('button', { name: '重新读取奖项核验选择', exact: true }).click()
  await page
    .getByRole('checkbox', { name: '允许公开奖项核验摘要：合成未审奖项', exact: true })
    .check()
  await page.getByRole('checkbox', { name: consent, exact: true }).check()
  await page.getByRole('button', { name: '保存奖项核验准备', exact: true }).click()
  await expect(page.getByText(/所选奖项没有当前版本的有效奖项通过结论/)).toBeVisible()
  await capture(page, 'unavailable')
  const other = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
  try {
    await account(other)
    const p = await other.newPage()
    await p.goto(`/account/experiences/${e.id}/award-verification-publication`)
    await expect(p.getByText('未找到可访问的资料', { exact: true })).toBeVisible()
    expect(await p.content()).not.toContain('合成未审奖项')
  } finally {
    await other.close()
  }
})
