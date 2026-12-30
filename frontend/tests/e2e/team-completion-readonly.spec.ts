import { serveReadonlyHeader } from './helpers/readonly-header'
import { expect, test } from '@playwright/test'

// Explicit synthetic API responses verify rendering only. Real transactions live in TeamCompletionApiIT.
for (const width of [1440, 1280]) {
  test(`completed cooperation stays distinct and read only at desktop width ${width}`, async ({
    page,
  }) => {
    await page.setViewportSize({ width, height: 1000 })
    const team = {
      id: '11',
      scopeId: '21',
      competitionRevisionId: '31',
      name: '合成合作完成团队（非真实）',
      goal: '只读展示测试',
      capacity: 3,
      memberCount: 0,
      lifecycle: 'COMPLETED',
      recruitmentStatus: 'CLOSED',
      version: 6,
      reviewStatus: 'APPROVED',
      recruitmentDeadline: '2026-11-14T00:00:00Z',
      createdAt: '2026-11-12T00:00:00Z',
      endedAt: '2026-11-14T00:00:00Z',
      endReason: '<img src=x onerror=alert(1)> 合成结束原因',
    }
    const writes: string[] = [],
      unexpected: string[] = []
    await page.route('**/api/v1/**', async (route) => {
      if (await serveReadonlyHeader(route)) return
      const request = route.request(),
        path = new URL(request.url()).pathname
      if (request.method() !== 'GET') writes.push(path)
      let data: unknown
      if (path === '/api/v1/me')
        data = { id: '1', nickname: '合成界面测试者', roles: ['USER'], visibility: 'PRIVATE' }
      else if (path === '/api/v1/me/teams') data = { items: [team], page: 1, size: 20, total: 1 }
      else if (path === '/api/v1/me/teams/11') data = team
      else if (path === '/api/v1/me/team-memberships/12')
        data = {
          membershipId: '12',
          teamId: '11',
          scopeId: '21',
          positionId: '15',
          roleSnapshot: 'MEMBER',
          currentCaptain: false,
          lifecycle: 'COMPLETED',
          teamVersion: 6,
          state: 'ENDED',
          joinedAt: team.createdAt,
          leftAt: team.endedAt,
          endReason: team.endReason,
        }
      else {
        unexpected.push(path)
        await route.fulfill({ status: 404, json: { code: 'NOT_FOUND' } })
        return
      }
      await route.fulfill({ json: { data } })
    })
    await page.goto('/account/teams')
    await expect(page.getByText('队长已标记站内合作完成', { exact: false })).toBeVisible()
    await expect(page.getByText('已解散', { exact: false })).toHaveCount(0)
    await page.getByRole('link', { name: team.name }).click()
    await expect(page.getByRole('heading', { name: '站内合作完成记录' })).toBeVisible()
    await expect(page.getByText(team.endReason, { exact: true })).toBeVisible()
    await expect(page.locator('.team-content img')).toHaveCount(0)
    await expect(page.getByRole('button', { name: '解散团队', exact: true })).toHaveCount(0)
    await page.screenshot({ path: `test-results/team-completion-${width}.png`, fullPage: true })
    await page.goto('/account/team-memberships/12')
    await expect(page.getByText('不自动取得评价资格', { exact: false })).toBeVisible()
    await expect(page.locator('form')).toHaveCount(0)
    await expect(page.getByText('团队已解散', { exact: false })).toHaveCount(0)
    await page.screenshot({
      path: `test-results/team-completion-member-${width}.png`,
      fullPage: true,
    })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    expect(writes).toEqual([])
    expect(unexpected).toEqual([])
  })
}
