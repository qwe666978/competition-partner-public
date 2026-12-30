import { serveReadonlyHeader } from './helpers/readonly-header'
import { expect, test } from '@playwright/test'

// Synthetic API responses cover interface states only, not backend persistence or real permissions.
for (const width of [1280, 1440]) {
  test(`synthetic nationwide states and staff navigation at desktop width ${width}`, async ({
    page,
  }) => {
    await page.setViewportSize({ width, height: 1000 })
    const name = '<img src=x onerror=alert(1)>合成招募长标题'.repeat(3)
    const item = {
      id: '11',
      scopeId: '21',
      competitionRevisionId: '31',
      recruitmentVersion: 1,
      name,
      goal: '合成合作目标（非真实招募）'.repeat(20),
      capacity: 5,
      memberCount: 1,
      recruitmentDeadline: '2099-01-01T00:00:00Z',
      cooperationMode: 'ONLINE',
      cityText: null,
      approvedAt: '2026-11-15T00:00:00Z',
    }
    const writes: string[] = [],
      unexpected: string[] = [],
      queries: string[] = []
    let mode: 'ok' | 'rate' | 'failure' = 'ok'
    let catalogMode: 'ok' | 'failure' | 'empty' = 'ok'
    let releaseFirst!: () => void
    const firstGate = new Promise<void>((resolve) => {
      releaseFirst = resolve
    })
    await page.route('**/api/v1/**', async (route) => {
      if (await serveReadonlyHeader(route)) return
      const request = route.request(),
        url = new URL(request.url())
      if (request.method() !== 'GET') writes.push(url.pathname)
      if (url.pathname === '/api/v1/me') {
        await route.fulfill({
          json: {
            data: {
              id: '999',
              nickname: '合成桌面审核账号的较长昵称（非真实人员）',
              roles: ['USER', 'MODERATOR', 'ADMIN'],
              visibility: 'PRIVATE',
            },
          },
        })
      } else if (url.pathname === '/api/v1/recruitment-skills') {
        await firstGate
        if (catalogMode === 'failure') {
          await route.fulfill({
            status: 500,
            json: { code: 'CATALOG_FAILED', message: '合成字典读取失败' },
          })
          return
        }
        await route.fulfill({
          json: {
            data:
              catalogMode === 'empty'
                ? []
                : [
                    {
                      id: '701',
                      code: 'DEMO',
                      domain: 'TECHNOLOGY',
                      name: '合成技能标签（非真实）',
                    },
                  ],
          },
        })
      } else if (url.pathname === '/api/v1/competition-categories') {
        await route.fulfill({
          json: { data: [{ code: 'TECHNOLOGY', name: '合成分类（非真实）' }] },
        })
      } else if (url.pathname === '/api/v1/teams') {
        queries.push(url.search)
        await firstGate
        if (mode === 'rate') {
          await route.fulfill({
            status: 429,
            headers: { 'Retry-After': '60' },
            json: { code: 'RATE_LIMITED', message: '招募查询过于频繁，请稍后重试' },
          })
          return
        }
        if (mode === 'failure') {
          await route.fulfill({
            status: 500,
            json: { code: 'READ_FAILED', message: '合成读取失败' },
          })
          return
        }
        await route.fulfill({
          json: {
            data: {
              items: [item, { ...item, id: '12', scopeId: '22', name: '第二赛事合成招募' }],
              page: Number(url.searchParams.get('page') ?? 1),
              size: 20,
              total: 2,
            },
          },
        })
      } else if (url.pathname === '/api/v1/teams/11') {
        await route.fulfill({ status: 404, json: { code: 'NOT_FOUND', message: '合成下架边界' } })
      } else {
        unexpected.push(url.pathname)
        await route.fulfill({ status: 404, json: { code: 'NOT_FOUND' } })
      }
    })
    try {
      await page.goto('/teams')
      await expect(page.locator('.el-skeleton')).toBeVisible()
      await expect(page.locator('.recruitment-search fieldset')).toHaveAttribute('disabled', '')
      await expect(page.getByLabel('关键词（最多100字符）', { exact: true })).toBeDisabled()
      await expect(page.getByRole('button', { name: '搜索招募', exact: true })).toBeDisabled()
      releaseFirst()
      await expect(page.locator('.public-recruitment-title')).toHaveCount(2)
      const nav = page.getByRole('navigation', { name: '主导航' })
      for (const menu of ['竞赛信息', '组队协作', '个人中心', '审核管理']) {
        await nav.locator('summary').filter({ hasText: menu }).click()
        if (menu === '组队协作') {
          await expect(nav.getByRole('link', { name: '寻找队伍', exact: true })).toHaveClass(
            /nav-current/,
          )
        }
        if (menu === '审核管理') {
          await expect(nav.getByRole('link', { name: '审核工作台', exact: true })).toBeVisible()
        }
        for (const link of await nav.getByRole('link').all()) {
          const bounds = await link.boundingBox()
          expect(bounds).not.toBeNull()
          expect(bounds!.x).toBeGreaterThanOrEqual(0)
          expect(bounds!.x + bounds!.width).toBeLessThanOrEqual(width)
        }
      }
      await page.keyboard.press('Escape')
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
        true,
      )
      const navBounds = await nav.boundingBox(),
        actionsBounds = await page.locator('.header-actions').boundingBox()
      expect(navBounds!.x + navBounds!.width).toBeLessThanOrEqual(actionsBounds!.x + 1)
      await expect(
        page.locator('.public-recruitment-list img,.public-recruitment-list script'),
      ).toHaveCount(0)
      await expect(
        page.getByRole('link', { name: '查看第二赛事合成招募的关联赛事', exact: true }),
      ).toHaveAttribute('href', '/competitions/22')
      await page.screenshot({
        path: `test-results/nationwide-recruitment-long-${width}.png`,
        fullPage: true,
      })
      const input = page.getByLabel('关键词（最多100字符）', { exact: true })
      await input.fill('100%_!')
      await page.getByLabel('技能需求标签', { exact: true }).selectOption('701')
      await page.getByLabel('岗位名称（最多100字符）', { exact: true }).fill('合成岗位')
      await input.press('Enter')
      await expect(page.locator('.recruitment-applied')).toContainText('100%_!')
      mode = 'rate'
      await page.getByRole('button', { name: '刷新招募列表', exact: true }).click()
      await expect(page.getByText('招募查询过于频繁，请稍后重试', { exact: true })).toBeVisible()
      await expect(page.locator('.public-recruitment-list')).toHaveCount(0)
      await page.screenshot({
        path: `test-results/nationwide-recruitment-rate-${width}.png`,
        fullPage: true,
      })
      await input.fill('unsaved')
      await page.getByLabel('岗位名称（最多100字符）', { exact: true }).fill('未提交岗位')
      mode = 'ok'
      await page.getByRole('button', { name: '重新加载', exact: true }).click()
      await expect(page.locator('.public-recruitment-title')).toHaveCount(2)
      expect(new URLSearchParams(queries.at(-1)).get('q')).toBe('100%_!')
      expect(new URLSearchParams(queries.at(-1)).get('positionQ')).toBe('合成岗位')
      expect(new URLSearchParams(queries.at(-1)).get('skillId')).toBe('701')
      mode = 'failure'
      await page.getByRole('button', { name: '刷新招募列表', exact: true }).click()
      await expect(page.getByText('合成读取失败', { exact: true })).toBeVisible()
      await expect(page.locator('.public-recruitment-list')).toHaveCount(0)
      mode = 'ok'
      await page.getByRole('button', { name: '重新加载', exact: true }).click()
      await expect(page.locator('.public-recruitment-title')).toHaveCount(2)
      catalogMode = 'failure'
      await page.getByRole('button', { name: '重新读取技能', exact: true }).click()
      await expect(page.getByText('技能字典暂不可用：', { exact: false })).toBeVisible()
      await expect(page.locator('.public-recruitment-title')).toHaveCount(2)
      await expect(page.getByLabel('技能需求标签', { exact: true })).toHaveValue('701')
      await page.screenshot({
        path: `test-results/skill-catalog-error-${width}.png`,
        fullPage: true,
      })
      catalogMode = 'empty'
      await page.getByRole('button', { name: '重新读取技能', exact: true }).click()
      await expect(page.getByText('已选编号不在当前启用字典中', { exact: false })).toBeVisible()
      await expect(page.getByLabel('技能需求标签', { exact: true })).toHaveValue('701')
      catalogMode = 'ok'
      await page.getByRole('button', { name: '重新读取技能', exact: true }).click()
      await expect(
        page
          .getByLabel('技能需求标签', { exact: true })
          .getByRole('option', { name: '合成技能标签（非真实） · 科技创新', exact: true }),
      ).toHaveCount(1)
      await page.locator('.public-recruitment-title').first().click()
      await expect(
        page.getByRole('heading', { name: '该招募当前不可浏览', exact: true }),
      ).toBeVisible()
      await expect(page.getByRole('link', { name: '选择岗位并申请', exact: true })).toHaveCount(0)
      const before = queries.length
      await page.goto('/teams?role=ADMIN')
      await expect(page.getByRole('heading', { name: '筛选参数不正确', exact: true })).toBeVisible()
      expect(queries).toHaveLength(before)
      await page.getByRole('button', { name: '重置条件', exact: true }).click()
      await expect(page.locator('.public-recruitment-title')).toHaveCount(2)
      expect(new URL(page.url()).search).toBe('')
      expect(writes).toEqual([])
      expect(unexpected).toEqual([])
    } finally {
      releaseFirst()
    }
  })
}
