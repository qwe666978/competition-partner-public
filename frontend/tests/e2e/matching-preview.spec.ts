import { randomUUID } from 'node:crypto'
import { expect, test, type BrowserContext } from '@playwright/test'
import { localReviewer, closeLocalReviewer } from './helpers/local-reviewer'
import type { Team } from '../../src/features/team/api'

// Real local HTTP/MySQL with explicitly synthetic accounts and event. No real official verification.
test.use({ trace: 'off' }) // Persistent reviewer credentials must not enter browser traces.
const site = 'http://127.0.0.1:5173'
async function read<T>(context: BrowserContext, path: string): Promise<T> {
  const response = await context.request.get(site + '/api/v1' + path)
  expect(response.status(), await response.text()).toBe(200)
  return (await response.json()).data as T
}
async function write<T>(
  context: BrowserContext,
  path: string,
  data: unknown,
  method = 'POST',
  expected = 200,
): Promise<T> {
  const csrf = await read<{ headerName: string; token: string }>(context, '/auth/csrf')
  const response = await context.request.fetch(site + '/api/v1' + path, {
    method,
    data,
    headers: { [csrf.headerName]: csrf.token, 'Idempotency-Key': randomUUID() },
  })
  expect(response.status(), await response.text()).toBe(expected)
  return (await response.json()).data as T
}
async function register(context: BrowserContext) {
  const email = `position-time-${randomUUID()}@example.test`,
    password = `Synthetic-${randomUUID()}`
  await write(
    context,
    '/auth/register',
    { email, password, nickname: '合成协作时间测试（非真实）', ageBand: 'ADULT' },
    'POST',
    201,
  )
  await write(context, '/auth/login', { email, password })
}
test('real user previews an approved position without scores or private fields', async ({
  browser,
}) => {
  test.setTimeout(240000)
  const owner = await browser.newContext({ baseURL: site, viewport: { width: 1440, height: 1000 } })
  const outsider = await browser.newContext({ baseURL: site })
  const reviewer = await localReviewer(browser)
  let teamId = ''
  try {
    // Each complete scenario stays below the production 20 team writes/minute quota.
    const pause = Math.ceil(Date.now() / 60000) * 60000 - Date.now() + 150
    test.info().annotations.push({
      type: 'rate-limit-pacing',
      description: `wait ${pause}ms for a fresh minute; no limiter disabled`,
    })
    await new Promise((resolve) => setTimeout(resolve, pause))
    await register(owner)
    await register(outsider)
    const now = Date.now(),
      day = 86400000
    const content = {
      title: `协作时间合成演示-${randomUUID()}（非真实赛事）`,
      categoryCode: 'TECHNOLOGY',
      summary: '仅验证本地真实事务，非真实赛事及官方认证。',
      eligibilityText: '自动化合成说明，不证明资格。',
      entryMode: 'TEAM',
      minMembers: 2,
      maxMembers: 5,
      locationMode: 'ONLINE',
      locationText: null,
      registrationOpensAt: new Date(now - day).toISOString(),
      registrationClosesAt: new Date(now + 7 * day).toISOString(),
      startsAt: null,
      endsAt: null,
      timeZone: 'Asia/Shanghai',
      sourceObservedAt: null,
      announcementUrl: 'https://example.com/synthetic-tags-notice',
      registrationUrl: 'https://example.com/synthetic-tags-register',
      registrationSuspension: 'UNREPORTED',
      eventProgress: 'SCHEDULED',
    }
    const source = await write<{ id: string; version: number }>(
      owner,
      '/me/competition-drafts',
      {
        identity: {
          seriesName: `合成目标系列-${randomUUID()}`,
          organizer: '自动化合成机构，非真实主办方',
          editionCode: 'synthetic',
          editionName: '合成演示届次',
          scopeCode: 'MAIN',
          scopeName: null,
        },
        content,
      },
      'POST',
      201,
    )
    const submitted = await write<{ revisionId: string; version: number }>(
      owner,
      `/me/competition-drafts/${source.id}/submit`,
      { expectedVersion: source.version },
    )
    const sourceReview = `/admin/competition-submissions/${submitted.revisionId}`
    const claim = await write<{ version: number }>(reviewer.context, sourceReview + '/claim', {
      expectedVersion: submitted.version,
    })
    await write(reviewer.context, sourceReview + '/approve', {
      expectedVersion: claim.version,
      checks: {
        sourceChecked: true,
        eligibilityChecked: true,
        rulesAndDatesChecked: true,
        domainsChecked: true,
        duplicatesChecked: true,
      },
    })
    const teamContent = {
      expectedCompetitionRevisionId: Number(submitted.revisionId),
      name: '合成目标团队（非真实）',
      goal: '原自由文字不推断结构化目标',
      capacity: 3,
      recruitmentDeadline: new Date(now + day).toISOString(),
      eligibilityAcknowledged: true,
    }
    teamId = (await write<{ id: string }>(owner, `/competitions/${source.id}/teams`, teamContent))
      .id
    const teamPath = `/me/teams/${teamId}`
    const draftBody = {
      expectedVersion: 1,
      content: teamContent,
      cooperationMode: 'ONLINE',
      captainPositionCode: 'DEV',
      positions: [{ code: 'DEV', title: '合成协作岗位', targetCount: 3, skills: [] }],
    }
    await write(owner, teamPath + '/recruitment-draft', draftBody, 'PUT')
    await write(
      owner,
      teamPath + '/matching-draft',
      { expectedVersion: 2, goals: ['AWARD'], cooperationPreferences: ['ASYNC'] },
      'PUT',
    )
    const submittedTeam = await write<{ id: string; teamVersion: number }>(
      owner,
      teamPath + '/recruitment-submissions',
      { expectedVersion: 3, eligibilityAcknowledged: true },
    )
    const task = '/admin/team-recruitment-submissions/' + submittedTeam.id
    await write(reviewer.context, task + '/claim', { expectedVersion: 1 })
    await write(reviewer.context, task + '/approve', {
      expectedVersion: 2,
      reason: '自动化合成测试，不代表实际人工审核',
      checks: {
        sourceChecked: true,
        eligibilityChecked: true,
        positionsChecked: true,
        contentSafetyChecked: true,
      },
    })
    const page = await outsider.newPage()
    await page.goto(`/teams/${teamId}`)
    await page.getByRole('link', { name: '查看此岗位匹配预览', exact: true }).click()
    await expect(page.getByRole('heading', { name: '条件待确认', exact: true })).toBeVisible()
    await expect(
      page.getByText(
        '当前没有匹配总分、成功率或候选排序；未显示分数不等于0分。请到合作岗位推荐查看经授权的分项与排序。',
        { exact: true },
      ),
    ).toBeVisible()
    for (const width of [1280, 1440]) {
      await page.setViewportSize({ width, height: 950 })
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
        true,
      )
      await page.screenshot({
        path: `test-results/matching-preview-${width}.png`,
        fullPage: true,
        animations: 'disabled',
      })
    }
    const previewUrl = page.url()
    await page.route(
      '**/api/v1/me/matches/**',
      async (route) => {
        const r = await route.fetch()
        const payload = await r.json()
        payload.data.score = 99
        await route.fulfill({ response: r, json: payload })
      },
      { times: 1 },
    )
    await page.getByRole('button', { name: '重新读取预览', exact: true }).click()
    await expect(page.getByRole('region', { name: '当前岗位预览结果', exact: true })).toHaveCount(0)
    await expect(
      page.getByText('预览结果无法完整核对，请重新读取；不会显示未经确认的数据。', { exact: true }),
    ).toBeVisible()
    await page.getByRole('button', { name: '重新读取预览', exact: true }).click()
    await expect(page.getByRole('heading', { name: '条件待确认', exact: true })).toBeVisible()
    await page.goto(
      previewUrl.replace('expectedRecruitmentVersion=4', 'expectedRecruitmentVersion=999999'),
    )
    await expect(page.getByText('未找到可访问的资料', { exact: true })).toBeVisible()
    await page.getByRole('link', { name: '返回招募详情', exact: true }).click()
    await expect(page.getByRole('heading', { name: '招募详情', exact: true })).toBeVisible()
    const ownerPage = await owner.newPage()
    await ownerPage.goto(previewUrl)
    await expect(ownerPage.getByText('未找到可访问的资料', { exact: true })).toBeVisible()
  } finally {
    try {
      if (teamId) {
        const t = await read<Team>(owner, `/me/teams/${teamId}`)
        if (t.lifecycle === 'ACTIVE')
          await write(owner, `/me/teams/${teamId}/dissolve`, {
            expectedVersion: t.version,
            reason: '合成匹配页面测试结束',
          })
      }
    } finally {
      await owner.close()
      await outsider.close()
      await closeLocalReviewer(reviewer.context)
    }
  }
})
test('guest preview never reads private matching data', async ({ page }) => {
  let reads = 0
  page.on('request', (r) => {
    if (r.url().includes('/api/v1/me/matches/')) reads++
  })
  await page.goto('/teams/1/positions/DEV/preview?expectedRecruitmentVersion=3')
  await expect(page.getByText('登录后继续', { exact: true })).toBeVisible()
  expect(reads).toBe(0)
})
