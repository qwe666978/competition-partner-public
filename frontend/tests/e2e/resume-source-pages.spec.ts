import { test, expect } from '@playwright/test'
import { fixture, freshMinute, write, closeTeam } from './helpers/experience-source'
test.use({ trace: 'off', actionTimeout: 20000 })
for (const team of [true, false])
  test(`real ${team ? 'membership' : 'event'} source independent preparation, publish and revoke`, async ({
    page,
    context,
    browser,
  }) => {
    test.setTimeout(300000)
    await freshMinute()
    const title = `合成来源摘要（非真实）-${Date.now()}`
    const f = await fixture(context, browser, { withTeam: team, sourceTitle: title })
    const guest = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
    try {
      if (team) {
        await page.goto(`/account/experiences/${f.id}/team-link`)
        await page.locator('input[type=radio]').first().check()
        await page.getByRole('checkbox', { name: '确认本次关联变更并保留旧版本' }).check()
        await page.getByRole('button', { name: '保存关联变更', exact: true }).click()
        await expect(
          page.getByText('团队关联已保存，生成第 2 版。旧版本保留。', { exact: true }),
        ).toBeVisible()
      } else
        await write(context, `/me/experiences/${f.id}/event-link`, {
          expectedVersion: 1,
          action: 'LINK',
          scopeId: String(f.scopeId),
          expectedCompetitionRevisionId: String(f.revisionId),
        })
      await write(context, `/me/experiences/${f.id}/publication-settings`, {
        expectedVersion: 0,
        expectedContentVersion: 2,
        enabled: true,
        fields: ['ROLE'],
        policyVersion: 'RESUME_PUBLICATION_V1',
        consentAccepted: true,
      })
      const profile = await write(context, '/me/resume-publication', {
        expectedVersion: 0,
        publicName: '合成来源展示',
        enabled: true,
        policyVersion: 'PUBLIC_RESUME_V1',
        consentAccepted: true,
      })
      await freshMinute()
      await page.goto(`/account/experiences/${f.id}/source-publication`)
      await expect(page.getByText('未授权来源公开', { exact: true })).toBeVisible()
      await page.getByRole('checkbox', { name: '允许发布当前版本的来源摘要', exact: true }).check()
      await page
        .getByRole('checkbox', { name: '我已核对来源公开范围，确认本次设置', exact: true })
        .check()
      const attempts: { key: string | undefined; body: unknown }[] = []
      await page.route(`**/api/v1/me/experiences/${f.id}/source-settings`, async (route) => {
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
      await page.getByRole('button', { name: '保存来源准备', exact: true }).click()
      await expect(page.getByText(/结果尚未确认/)).toBeVisible()
      await page.getByRole('button', { name: '重试原请求', exact: true }).click()
      await expect(page.getByText(/来源设置回执已确认/)).toBeVisible()
      expect(attempts).toHaveLength(2)
      expect(attempts[1]).toEqual(attempts[0])
      await page.unrouteAll({ behavior: 'wait' })
      const visitor = await guest.newPage()
      await visitor.goto(`/resumes/${profile.publicId}`)
      await expect(visitor.getByText(/当前没有可展示的公开经历/)).toBeVisible()
      await page.getByRole('button', { name: '重新读取来源设置', exact: true }).click()
      await expect(page.getByText('来源准备完成，仍须确认发布', { exact: true })).toBeVisible()
      for (const width of [1280, 1440]) {
        await page.setViewportSize({ width, height: 1000 })
        expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
          true,
        )
        await page.screenshot({
          path: `output/playwright/source-${team ? 'team' : 'event'}-${width}.png`,
          fullPage: true,
        })
      }
      await page.getByRole('link', { name: '前往确认发布', exact: true }).click()
      await page
        .getByRole('checkbox', { name: '我已核对当前版本、字段和操作范围', exact: true })
        .check()
      const request = page.waitForRequest(
        (r) => r.method() === 'POST' && r.url().endsWith('/publication'),
      )
      await page.getByRole('button', { name: '确认发布此版本', exact: true }).click()
      expect((await request).postDataJSON().expectedSourceSettingsVersion).toBe(1)
      await expect(page.getByText(/发布回执已确认/)).toBeVisible()
      await visitor.reload()
      await expect(
        visitor.getByText(`${team ? '存在站内成员历史' : '用户自述关联'} · ${title}`, {
          exact: true,
        }),
      ).toBeVisible()
      expect(await visitor.content()).not.toContain('合成私有队名不应暴露')
      await visitor.screenshot({
        path: `output/playwright/source-visitor-${team ? 'team' : 'event'}.png`,
        fullPage: true,
      })
      await freshMinute()
      await page.goto(`/account/experiences/${f.id}/source-publication`)
      await page
        .getByRole('checkbox', { name: '允许发布当前版本的来源摘要', exact: true })
        .uncheck()
      await page
        .getByRole('checkbox', { name: '我已核对来源公开范围，确认本次设置', exact: true })
        .check()
      await page.getByRole('button', { name: '保存来源准备', exact: true }).click()
      await expect(page.getByText(/来源设置回执已确认/)).toBeVisible()
      await visitor.reload()
      await expect(visitor.getByText(/当前没有可展示的公开经历/)).toBeVisible()
    } finally {
      await guest.close()
      await closeTeam(context, f.teamId)
    }
  })
