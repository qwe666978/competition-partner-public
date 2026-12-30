import { serveReadonlyHeader } from './helpers/readonly-header'
import { expect, test } from '@playwright/test'
import { context as fixture } from '../../src/features/team/migration/testFixtures'

// Synthetic browser responses verify layout/loading/privacy only; no real permissions or persistence claim.
for (const width of [1280, 1440]) {
  test(`synthetic migration loading, no source, failure and denial at desktop ${width}`, async ({
    page,
  }) => {
    await page.setViewportSize({ width, height: 1000 })
    const team = { ...fixture.team, name: '合成来源不可用团队（非真实）'.repeat(4) }
    const writes: string[] = [],
      unexpected: string[] = []
    let mode = 'loading',
      release!: () => void
    const gate = new Promise<void>((done) => {
      release = done
    })
    await page.route('**/api/v1/**', async (route) => {
      if (await serveReadonlyHeader(route)) return
      const request = route.request(),
        path = new URL(request.url()).pathname
      if (request.method() !== 'GET') writes.push(path)
      let data: unknown
      if (path === '/api/v1/me')
        data = { id: '1', nickname: '合成界面用户', roles: ['USER'], visibility: 'PRIVATE' }
      else if (path === '/api/v1/me/teams/11') {
        if (mode === 'loading') await gate
        if (mode === 'failure' || mode === 'denied') {
          await route.fulfill({
            status: mode === 'failure' ? 500 : 403,
            json: {
              code: 'SYNTHETIC',
              message: mode === 'failure' ? '合成读取失败，请重试' : '合成权限不足',
            },
          })
          return
        }
        data = team
      } else if (path === '/api/v1/me/teams/11/source-migration-preview')
        data = {
          ...fixture.preview,
          latestPublicSource: null,
          automaticChecksPassed: false,
          blockers: ['SOURCE_NOT_PUBLIC'],
        }
      else {
        unexpected.push(path)
        await route.fulfill({ status: 404, json: { code: 'NOT_FOUND' } })
        return
      }
      await route.fulfill({ json: { data } })
    })
    await page.goto('/account/teams/11/source-migration')
    await expect(page.getByLabel('正在读取资料', { exact: true })).toBeVisible()
    await expect(page.locator('form')).toHaveCount(0)
    mode = 'empty'
    release()
    await expect(page.getByText('暂无公开来源', { exact: true })).toBeVisible()
    await expect(page.locator('form')).toHaveCount(0)
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({
      path: `test-results/source-migration-unavailable-${width}.png`,
      fullPage: true,
    })
    mode = 'failure'
    await page.getByRole('button', { name: '重新预检来源', exact: true }).click()
    await expect(page.getByText('合成读取失败，请重试', { exact: true })).toBeVisible()
    await expect(page.getByRole('heading', { name: team.name, exact: true })).toHaveCount(0)
    mode = 'denied'
    await page.getByRole('button', { name: '重新预检来源', exact: true }).click()
    await expect(
      page.getByRole('heading', { name: '没有此页面的操作权限', exact: true }),
    ).toBeVisible()
    await expect(page.locator('form')).toHaveCount(0)
    await expect(page.getByRole('heading', { name: team.name, exact: true })).toHaveCount(0)
    await page.screenshot({
      path: `test-results/source-migration-denied-${width}.png`,
      fullPage: true,
    })
    expect(writes).toEqual([])
    expect(unexpected).toEqual([])
  })
}
