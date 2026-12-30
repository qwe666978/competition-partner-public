import { test, expect, type Page } from '@playwright/test'
import { evidenceFixture } from './helpers/evidence-review'
import { account, write, freshMinute } from './helpers/experience-source'
import { localReviewer, closeLocalReviewer } from './helpers/local-reviewer'

test.use({ trace: 'off', actionTimeout: 20000 })
async function capture(page: Page, name: string) {
  for (const width of [1280, 1440]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({
      path: `output/playwright/notification-${name}-${width}.png`,
      fullPage: true,
    })
  }
}
test('real generic result notification navigates only to owner record and read is explicit', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(240000)
  await freshMinute()
  const f = await evidenceFixture(context)
  const request = await write(context, `/me/experiences/${f.id}/revisions/1/evidence-reviews`, {
    awardId: null,
    policyVersion: 'EVIDENCE_REVIEW_V1',
    fileIds: [f.file],
    consentAccepted: true,
  })
  const reviewer = await localReviewer(browser)
  try {
    await write(reviewer.context, `/admin/evidence-review-tasks/${request.requestId}/claim`, {
      expectedRequestVersion: 1,
    })
    const privateNote = '合成私有核对说明：不得复制到通知预览，不代表主办方确认。'
    await write(reviewer.context, `/admin/evidence-review-tasks/${request.requestId}/decision`, {
      expectedRequestVersion: 2,
      decision: 'APPROVED',
      note: privateNote,
    })
    await page.goto('/notifications')
    await expect(
      page.getByRole('heading', { name: '材料审核结果已更新', exact: true }),
    ).toBeVisible()
    await expect(page.getByText('未读1条', { exact: true })).toBeVisible()
    expect(await page.content()).not.toContain(privateNote)
    expect(await page.content()).not.toContain('合成审核经历（非真实）')
    const path = `/account/experiences/${f.id}/revisions/1/evidence-reviews/${request.requestId}`
    await expect(page.getByRole('link', { name: '查看相关事项', exact: true })).toHaveAttribute(
      'href',
      path,
    )
    await capture(page, 'inbox')
    await page.getByRole('link', { name: '查看相关事项', exact: true }).click()
    await expect(page).toHaveURL('http://127.0.0.1:5173' + path)
    await expect(page.getByRole('heading', { name: '材料审核通过', exact: true })).toBeVisible()
    await expect(page.getByText(privateNote, { exact: true })).toBeVisible()
    let data = (await (await context.request.get('/api/v1/notifications')).json()).data
    expect(data.unreadCount).toBe(1)
    expect(data.total).toBe(1)
    const notificationId = data.items[0].id
    await page.goto('/notifications')
    await page.getByRole('button', { name: '标为已读', exact: true }).click()
    await expect(page.getByText('未读0条', { exact: true })).toBeVisible()
    await expect(page.getByRole('button', { name: '标为已读', exact: true })).toHaveCount(0)
    await capture(page, 'read')
    data = (await (await context.request.get('/api/v1/notifications')).json()).data
    expect(data.total).toBe(1)
    expect(data.items[0].readAt).not.toBeNull()
    const other = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
    try {
      await account(other)
      expect((await (await other.request.get('/api/v1/notifications')).json()).data.total).toBe(0)
      await write(other, `/notifications/${notificationId}/read`, undefined, 'PUT', 404)
      const otherPage = await other.newPage()
      await otherPage.goto(path)
      await expect(otherPage.getByText('未找到可访问的资料', { exact: true })).toBeVisible()
      expect(await otherPage.content()).not.toContain(privateNote)
    } finally {
      await other.close()
    }
    const reviewerInbox = (
      await (
        await reviewer.context.request.get('http://127.0.0.1:5173/api/v1/notifications')
      ).json()
    ).data
    expect(
      reviewerInbox.items.some((item: { targetPath: string }) => item.targetPath === path),
    ).toBe(false)
  } finally {
    await closeLocalReviewer(reviewer.context)
  }
})
