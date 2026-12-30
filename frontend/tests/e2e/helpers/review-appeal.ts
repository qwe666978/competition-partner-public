import { expect, type BrowserContext, type Page } from '@playwright/test'
import { randomUUID } from 'node:crypto'
import { execFileSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'
export const credentials = new Map<BrowserContext, { email: string; password: string }>()
export const base = 'http://127.0.0.1:5176'
export const reason = '<script>合成私有申诉（非真实）</script>\n 原文 '
export async function write(
  context: BrowserContext,
  path: string,
  body: unknown,
  status = 200,
  requestKey = randomUUID(),
) {
  const csrf = (await (await context.request.get(base + '/api/v1/auth/csrf')).json()).data
  const response = await context.request.post(base + '/api/v1' + path, {
    data: body,
    headers: { [csrf.headerName]: csrf.token, 'Idempotency-Key': requestKey },
  })
  expect(response.status()).toBe(status)
  return (await response.json()).data
}
export async function user(context: BrowserContext) {
  const email = `appeal-browser-${randomUUID()}@example.test`,
    password = `Synthetic-${randomUUID()}`
  const r = await write(
    context,
    '/auth/register',
    { email, password, nickname: '合成申诉测试用户', ageBand: 'ADULT' },
    201,
  )
  await write(context, '/auth/login', { email, password })
  credentials.set(context, { email, password })
  return String(r.id)
}
export function seed(owner: string, partner: string) {
  const r = JSON.parse(
    execFileSync(
      'pwsh',
      [
        '-NoProfile',
        '-File',
        fileURLToPath(new URL('../../../../scripts/seed-review-appeal-pages.ps1', import.meta.url)),
        '-OwnerId',
        owner,
        '-PartnerId',
        partner,
      ],
      { encoding: 'utf8', windowsHide: true, timeout: 30000 },
    ),
  )
  expect(r.synthetic).toBe(true)
  return String(r.teamId)
}
export async function prepare(
  a: BrowserContext,
  b: BrowserContext,
  team: string,
  owner: string,
  partner: string,
) {
  await write(a, `/me/teams/${team}/cooperation-windows/${partner}`, {
    policyVersion: 'P10_V1',
    confirmed: true,
  })
  const score = {
    policyVersion: 'P10_V1',
    confirmed: true,
    scores: {
      completion: 1,
      communication: 2,
      punctuality: 3,
      collaboration: 4,
      responsibility: 5,
    },
    explanation: '合成作者私有说明，不可展示',
  }
  await write(a, `/me/teams/${team}/reviews/${partner}`, score)
  await write(b, `/me/teams/${team}/reviews/${owner}`, score)
  await write(a, `/me/teams/${team}/reviews/${partner}/score-sharing`, {
    policyVersion: 'RECIPIENT_SCORES_V1',
    expectedVersion: 0,
    allowScores: true,
    confirmed: true,
  })
}
export async function capture(page: Page, state: string, prefix: string) {
  for (const width of [1280, 1440]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({
      path: `output/playwright/${prefix}-${state}-${width}.png`,
      fullPage: true,
    })
  }
}
export function cleanup(a: string, b: string, team: string) {
  const result = JSON.parse(
    execFileSync(
      'pwsh',
      [
        '-NoProfile',
        '-File',
        fileURLToPath(
          new URL('../../../../scripts/cleanup-review-appeal-pages.ps1', import.meta.url),
        ),
        '-OwnerId',
        a,
        '-PartnerId',
        b,
        '-TeamId',
        team,
      ],
      { encoding: 'utf8', windowsHide: true, timeout: 30000 },
    ),
  )
  expect(result.cleaned).toBe(true)
}
export async function nextMinute() {
  await new Promise((r) => setTimeout(r, 60000 - (Date.now() % 60000) + 250))
}
export async function staff(context: BrowserContext, role: 'MODERATOR' | 'ADMIN') {
  const id = await user(context)
  const r = JSON.parse(
    execFileSync(
      'pwsh',
      [
        '-NoProfile',
        '-File',
        fileURLToPath(
          new URL('../../../../scripts/grant-review-appeal-test-role.ps1', import.meta.url),
        ),
        '-UserId',
        id,
        '-Role',
        role,
      ],
      { encoding: 'utf8', windowsHide: true, timeout: 30000 },
    ),
  )
  expect(r.synthetic).toBe(true)
  await write(context, '/auth/login', credentials.get(context)!)
  return id
}
export async function submitted(a: BrowserContext, b: BrowserContext) {
  const owner = await user(a),
    partner = await user(b),
    team = seed(owner, partner)
  await prepare(a, b, team, owner, partner)
  const root = `/me/teams/${team}/received-reviews/${owner}/appeal`
  expect((await b.request.get(base + '/api/v1' + root.replace('/appeal', ''))).status()).toBe(200)
  const appeal = await write(b, root, {
    policyVersion: 'REVIEW_APPEAL_SUBMIT_V1',
    confirmed: true,
    reason,
  })
  return {
    a: owner,
    b: partner,
    team,
    id: String(appeal.id),
    root,
    own: `/account/teams/${team}/received-reviews/${owner}/appeal/review-authorization`,
  }
}
