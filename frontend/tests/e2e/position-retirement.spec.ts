import { openTeamMenu } from './helpers/account-navigation'
import { randomUUID } from 'node:crypto'
import { expect, test, type APIResponse, type BrowserContext, type Page } from '@playwright/test'
import { localReviewer, closeLocalReviewer } from './helpers/local-reviewer'
import type { Team } from '../../src/features/team/api'
import type { RecruitmentDraft } from '../../src/features/team/recruitment/api'

// Real local APIs and database. Synthetic accounts/source approvals do not verify real events.
test.use({ trace: 'off' }) // Persistent reviewer credentials never enter browser traces.
const site = 'http://127.0.0.1:5173'
interface SourceDraft {
  id: string
  version: number
  revisionId: string
  content: Record<string, unknown>
}
interface TeamSubmission {
  id: string
  reviewVersion: number
}
async function limited(send: () => Promise<APIResponse>) {
  let response = await send()
  if (response.status() === 429) {
    const seconds = Number(response.headers()['retry-after'])
    expect(seconds).toBeGreaterThan(0)
    expect(seconds).toBeLessThanOrEqual(60)
    test
      .info()
      .annotations.push({ type: 'rate-limit-wait', description: `${seconds}s, one bounded retry` })
    await new Promise((resolve) => setTimeout(resolve, seconds * 1000))
    response = await send()
  }
  return response
}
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
  const token = await read<{ headerName: string; token: string }>(context, '/auth/csrf')
  const key = randomUUID()
  const response = await limited(() =>
    context.request.fetch(site + '/api/v1' + path, {
      method,
      data,
      headers: { [token.headerName]: token.token, 'Idempotency-Key': key },
    }),
  )
  expect(response.status(), await response.text()).toBe(expected)
  return (await response.json()).data as T
}
async function register(context: BrowserContext) {
  const email = `position-browser-${randomUUID()}@example.test`,
    password = `Synthetic-${randomUUID()}`
  await write(
    context,
    '/auth/register',
    { email, password, nickname: '合成岗位测试用户（非真实）', ageBand: 'ADULT' },
    'POST',
    201,
  )
  await write(context, '/auth/login', { email, password })
}
async function fromPage(page: Page, path: string, button: string, method = 'POST') {
  const response = page.waitForResponse(
    (r) => new URL(r.url()).pathname === '/api/v1' + path && r.request().method() === method,
  )
  await page.getByRole('button', { name: button, exact: true }).click()
  let result = await response
  if (result.status() === 429) {
    const seconds = Number(result.headers()['retry-after'])
    expect(seconds).toBeGreaterThan(0)
    expect(seconds).toBeLessThanOrEqual(60)
    const originalBody = result.request().postDataJSON(),
      originalKey = result.request().headers()['idempotency-key']
    test.info().annotations.push({ type: 'rate-limit-wait', description: `${seconds}s, UI retry` })
    await new Promise((resolve) => setTimeout(resolve, seconds * 1000))
    const retry = page.waitForResponse(
      (r) => new URL(r.url()).pathname === '/api/v1' + path && r.request().method() === method,
    )
    await page.getByRole('button', { name: button, exact: true }).click()
    result = await retry
    expect(result.request().postDataJSON()).toEqual(originalBody)
    expect(result.request().headers()['idempotency-key']).toBe(originalKey)
  }
  expect(result.status(), await result.text()).toBe(200)
  return result
}

test('real captain omits and restores occupied roles, retires after review and uses a fresh code', async ({
  browser,
}) => {
  test.setTimeout(300000)
  const owner = await browser.newContext({ baseURL: site, viewport: { width: 1440, height: 1000 } })
  const member = await browser.newContext({ baseURL: site })
  const candidate = await browser.newContext({ baseURL: site })
  const reviewer = await localReviewer(browser)
  let teamId = ''
  try {
    for (const context of [owner, member, candidate]) await register(context)
    const page = await owner.newPage()
    const now = Date.now(),
      day = 86400000
    const source = await write<SourceDraft>(
      owner,
      '/me/competition-drafts',
      {
        identity: {
          seriesName: `合成岗位系列-${randomUUID()}`,
          organizer: '合成测试机构，非真实主办方',
          editionCode: 'synthetic',
          editionName: '非真实演示届次',
          scopeCode: 'MAIN',
          scopeName: null,
        },
        content: {
          title: `空岗浏览器演示-${randomUUID()}（非真实赛事）`,
          categoryCode: 'TECHNOLOGY',
          summary: '合成流程，非官方认证。',
          eligibilityText: '合成资格，不代表真实参赛资格。',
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
          announcementUrl: 'https://example.com/synthetic-position-notice',
          registrationUrl: 'https://example.com/synthetic-position-registration',
          registrationSuspension: 'UNREPORTED',
          eventProgress: 'SCHEDULED',
        },
      },
      'POST',
      201,
    )
    const submitted = await write<SourceDraft>(
      owner,
      '/me/competition-drafts/' + source.id + '/submit',
      { expectedVersion: source.version },
    )
    const sourceReview = '/admin/competition-submissions/' + submitted.revisionId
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
    const content = {
      expectedCompetitionRevisionId: Number(submitted.revisionId),
      name: '合成空岗团队（非真实）',
      goal: '仅验证工作稿与审核事务，不代表官方报名',
      capacity: 3,
      recruitmentDeadline: new Date(now + day).toISOString(),
      eligibilityAcknowledged: true,
    }
    const created = await write<{ id: string }>(
      owner,
      '/competitions/' + source.id + '/teams',
      content,
    )
    teamId = created.id
    const teamPath = '/me/teams/' + teamId
    const detail = () => read<Team>(owner, teamPath)
    const draft = () => read<RecruitmentDraft>(owner, teamPath + '/recruitment-draft')
    const submit = () =>
      detail().then((t) =>
        write<{ id: string }>(owner, teamPath + '/recruitment-submissions', {
          expectedVersion: t.version,
          eligibilityAcknowledged: true,
        }),
      )
    const review = async (id: string) => {
      const path = '/admin/team-recruitment-submissions/' + id
      const c = await write<TeamSubmission>(reviewer.context, path + '/claim', {
        expectedVersion: 1,
      })
      await write(reviewer.context, path + '/approve', {
        expectedVersion: c.reviewVersion,
        reason: '合成测试审核，不是实际人工核验',
        checks: {
          sourceChecked: true,
          eligibilityChecked: true,
          positionsChecked: true,
          contentSafetyChecked: true,
        },
      })
    }
    await write(
      owner,
      teamPath + '/recruitment-draft',
      {
        expectedVersion: 1,
        content,
        cooperationMode: 'ONLINE',
        captainPositionCode: 'DEV',
        positions: [
          { code: 'DEV', title: '合成队长岗位', targetCount: 1, skills: [] },
          { code: 'DESIGN', title: '合成设计岗位', targetCount: 1, skills: [] },
          { code: 'EXTRA', title: '合成历史岗位', targetCount: 1, skills: [] },
        ],
      },
      'PUT',
    )
    await review((await submit()).id)
    const original = await draft()
    const apply = (context: BrowserContext, positionCode: string) =>
      write<{ id: string }>(context, '/teams/' + teamId + '/applications', {
        expectedRecruitmentVersion: 3,
        positionCode,
        message: '合成申请意向',
        eligibilityAcknowledged: true,
      })
    const joined = await apply(member, 'DESIGN')
    const pending = await apply(candidate, 'EXTRA')
    await write(owner, teamPath + '/recruitment-draft/revise', {
      expectedVersion: (await detail()).version,
    })
    const openEditor = async () => {
      await page.goto('/account/teams/' + teamId + '/recruitment')
      await expect(page.getByLabel('团队名称', { exact: true })).toHaveValue(content.name)
    }
    const save = async () => {
      await page.getByRole('checkbox', { name: /我已核对资格、岗位人数和队长主岗位/ }).check()
      const result = await fromPage(
        page,
        teamPath + '/recruitment-draft',
        '保存私有招募草稿',
        'PUT',
      )
      await expect(
        page.getByText('私有招募草稿已保存，公开内容以审核状态为准。', { exact: true }),
      ).toBeVisible()
      return result.request().postDataJSON()
    }
    const omit = async (code: string) => {
      await page
        .locator('fieldset.position-editor')
        .filter({ has: page.locator('#' + code + '-title') })
        .getByRole('button', { name: '从工作稿停用', exact: true })
        .click()
    }
    await openEditor()
    await omit('DESIGN')
    await page.locator('#DEV-target').fill('2')
    const body = await save()
    expect(body.omittedPositionCodes).toEqual(['DESIGN'])
    expect(body).not.toHaveProperty('omittedPositions')
    expect((await owner.request.get(site + '/api/v1/teams/' + teamId)).status()).toBe(200)
    for (const width of [1280, 1440]) {
      await page.setViewportSize({ width, height: 1000 })
      await page.locator('.omitted-positions').scrollIntoViewIfNeeded()
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
        true,
      )
      await page.screenshot({
        path: `test-results/position-omission-${width}.png`,
        fullPage: true,
        animations: 'disabled',
      })
    }
    await write(owner, teamPath + '/applications/' + joined.id + '/approve', {
      expectedVersion: 1,
      reason: '旧已审公开仍可合法入队',
      eligibilityAcknowledged: true,
    })
    await write(
      owner,
      teamPath + '/recruitment-submissions',
      { expectedVersion: (await detail()).version, eligibilityAcknowledged: true },
      'POST',
      409,
    )
    await openEditor()
    await expect(page.locator('.omitted-positions')).toContainText('读取时已占 1 人')
    await expect(page.locator('.omitted-positions')).toContainText('请先恢复原岗')
    await page.screenshot({
      path: 'test-results/position-omission-occupied.png',
      fullPage: true,
      animations: 'disabled',
    })
    await page.getByRole('button', { name: '恢复岗位 合成设计岗位', exact: true }).click()
    await page.locator('#DEV-target').fill('1')
    const restored = await save()
    expect(restored).not.toHaveProperty('omittedPositionCodes')
    expect((await draft()).positions.find((p) => p.code === 'DESIGN')?.id).toBe(
      original.positions.find((p) => p.code === 'DESIGN')?.id,
    )
    const memberships = await read<{
      items: { membershipId: string; teamId: string; version: number }[]
    }>(member, '/me/team-memberships')
    const relation = memberships.items.find((m) => m.teamId === teamId)!
    expect(relation).toBeTruthy()
    const roster = await read<{ teamVersion: number }>(member, teamPath + '/members')
    await write(member, '/me/team-memberships/' + relation.membershipId + '/leave', {
      expectedTeamVersion: roster.teamVersion,
      reasonCode: 'OTHER',
    })
    await openEditor()
    await omit('DESIGN')
    await omit('EXTRA')
    await page.locator('#DEV-target').fill('3')
    await save()
    const other = await member.newPage()
    await other.goto('/account/teams/' + teamId + '/recruitment')
    await expect(
      other.getByRole('heading', { name: '未找到可访问的资料', exact: true }),
    ).toBeVisible()
    await expect(other.getByRole('button', { name: /恢复岗位/ })).toHaveCount(0)
    await openTeamMenu(page, '核对赛事来源、岗位变动和已有提交')
    await page.getByRole('link', { name: '查看招募提交记录', exact: true }).click()
    await page
      .getByRole('checkbox', { name: '我已核对已保存草稿及参赛资格，确认提交待处理', exact: true })
      .check()
    const newSubmission = await fromPage(
      page,
      teamPath + '/recruitment-submissions',
      '提交招募待处理',
    )
    expect((await owner.request.get(site + '/api/v1/teams/' + teamId)).status()).toBe(404)
    await review((await newSubmission.json()).data.id)
    expect((await owner.request.get(site + '/api/v1/teams/' + teamId)).status()).toBe(200)
    expect((await draft()).omittedPositions).toEqual([])
    expect((await draft()).positions.map((p) => p.code)).toEqual(['DEV'])
    await write(
      owner,
      teamPath + '/applications/' + pending.id + '/approve',
      { expectedVersion: 1, reason: '旧请求不能换绑新版', eligibilityAcknowledged: true },
      'POST',
      409,
    )
    await write(owner, teamPath + '/recruitment-draft/revise', {
      expectedVersion: (await detail()).version,
    })
    const current = await draft()
    await write(
      owner,
      teamPath + '/recruitment-draft',
      {
        expectedVersion: current.team.version,
        content,
        cooperationMode: 'ONLINE',
        captainPositionCode: 'DEV',
        positions: [
          { code: 'DEV', title: '合成队长岗位', targetCount: 2, skills: [] },
          { code: 'DESIGN', title: '不能复用正式退役码', targetCount: 1, skills: [] },
        ],
      },
      'PUT',
      400,
    )
    await openEditor()
    await expect(page.getByRole('button', { name: /恢复岗位/ })).toHaveCount(0)
    await page.getByRole('button', { name: '添加岗位', exact: true }).click()
    const newRole = page.locator('fieldset.position-editor').last()
    await newRole.getByLabel('岗位名称', { exact: true }).fill('合成新设计岗位')
    await page.locator('#DEV-target').fill('2')
    const fresh = await save()
    expect(fresh.positions[1].code).toMatch(/^P_[a-f0-9]{32}$/)
    expect(fresh.positions[1].code).not.toBe('DESIGN')
  } finally {
    if (teamId) {
      const t = await read<Team>(owner, '/me/teams/' + teamId)
      if (t.lifecycle === 'ACTIVE')
        await write(owner, '/me/teams/' + teamId + '/complete', {
          expectedVersion: t.version,
          reason: '合成测试结束，保留历史',
          confirmed: true,
        })
    }
    await closeLocalReviewer(reviewer.context)
    await Promise.all([owner.close(), member.close(), candidate.close()])
  }
})
