import { test, expect, type Page } from '@playwright/test'
import {
  base,
  reason,
  write,
  user,
  staff,
  submitted,
  cleanup,
  nextMinute,
  credentials,
  capture as capturePage,
} from './helpers/review-appeal'
import { randomUUID } from 'node:crypto'
const capture = (page: Page, state: string) =>
  capturePage(page, state, 'review-appeal-notification')
const sharedNote = '<script>合成通知测试说明（非真实）</script>\n 仅供核对 '
const genericBody =
  '一份与你有关的合作评价申诉已结案。请主动查看处理结果；通知不包含评分、申诉理由或处理说明，也不代表官方认定。'
test.use({ actionTimeout: 20000 })
for (const outcome of ['KEEP_RULES', 'HIDE_RECEIVED'] as const) {
  test(
    'real notification navigation and explicit read: ' + outcome,
    async ({ page, context, browser }) => {
      test.setTimeout(300000)
      const a = await browser.newContext({ baseURL: base }),
        reviewer = await browser.newContext({ baseURL: base }),
        other = await browser.newContext({ baseURL: base })
      let f: Awaited<ReturnType<typeof submitted>> | undefined
      try {
        await nextMinute()
        f = await submitted(a, context)
        await staff(reviewer, 'MODERATOR')
        await user(other)
        await nextMinute() // Preserve the actual default five review writes per minute.
        await write(context, f.root + '/review-authorization', {
          policyVersion: 'REVIEW_APPEAL_ACCESS_V1',
          expectedVersion: 0,
          allowReview: true,
          confirmed: true,
        })
        await write(reviewer, '/admin/review-appeal-tasks/' + f.id + '/claim', {
          policyVersion: 'REVIEW_APPEAL_ACCESS_V1',
          confirmed: true,
        })
        const decisionPath = '/admin/review-appeal-tasks/' + f.id + '/decision',
          key = randomUUID()
        const body = {
          policyVersion: 'REVIEW_APPEAL_DECISION_V1',
          outcome,
          explanation: sharedNote,
          confirmed: true,
        }
        const receipt = await write(reviewer, decisionPath, body, 200, key)
        const paths = {
          received: '/account/teams/' + f.team + '/received-reviews/' + f.a + '/appeal/decision',
          authored: '/account/teams/' + f.team + '/reviews/' + f.b + '/appeal-decision',
        }
        const authorPage = await a.newPage()
        let scoreReads = 0,
          readWrites = 0
        for (const p of [page, authorPage])
          p.on('request', (r) => {
            const path = new URL(r.url()).pathname
            if (
              r.method() === 'GET' &&
              /^\/api\/v1\/me\/teams\/\d+\/received-reviews\/\d+$/.test(path)
            )
              scoreReads++
            if (r.method() === 'PUT' && /^\/api\/v1\/notifications\/\d+\/read$/.test(path))
              readWrites++
          })
        for (const [p, c, path, isAuthor] of [
          [page, context, paths.received, false],
          [authorPage, a, paths.authored, true],
        ] as const) {
          await p.goto('/notifications')
          await expect(
            p.getByRole('heading', { name: '合作评价申诉处理结果已更新', exact: true }),
          ).toBeVisible()
          await expect(p.getByText('未读1条', { exact: true })).toBeVisible()
          await expect(p.getByText(genericBody, { exact: true })).toBeVisible()
          const inbox = (await (await c.request.get(base + '/api/v1/notifications')).json()).data
          expect(inbox.total).toBe(1)
          expect(inbox.items[0].kind).toBe('REVIEW_APPEAL_DECIDED')
          expect(inbox.items[0].targetPath).toBe(path)
          expect(inbox.items[0].readAt).toBeNull()
          expect(await p.locator('body').innerText()).not.toContain(sharedNote)
          expect(await p.locator('body').innerText()).not.toContain(reason)
          await expect(p.getByRole('link', { name: '查看相关事项', exact: true })).toHaveAttribute(
            'href',
            path,
          )
          if (outcome === 'KEEP_RULES') await capture(p, isAuthor ? 'author' : 'inbox')
          const before = readWrites
          await p.getByRole('link', { name: '查看相关事项', exact: true }).click()
          await expect(p).toHaveURL(base + path)
          await expect(
            p.getByRole('heading', {
              name: isAuthor ? '本人所写评价的申诉结果' : '本人申诉的处理结果',
              exact: true,
            }),
          ).toBeVisible()
          await expect(p.locator('.decision-note')).toHaveText(sharedNote)
          expect(await p.locator('body').innerText()).not.toContain(reason)
          await expect(p.locator('script').filter({ hasText: '合成通知测试说明' })).toHaveCount(0)
          expect(readWrites).toBe(before) // Reading a result is not marking a notice as read.
          const after = (await (await c.request.get(base + '/api/v1/notifications')).json()).data
          expect(after.unreadCount).toBe(1)
          expect(after.items[0].id).toBe(inbox.items[0].id)
          if (!isAuthor) await capture(p, outcome === 'KEEP_RULES' ? 'result-keep' : 'result-hide')
          await p.goto('/notifications')
          await p.getByRole('button', { name: '标为已读', exact: true }).click()
          await expect(p.getByText('未读0条', { exact: true })).toBeVisible()
          await expect(p.getByRole('button', { name: '标为已读', exact: true })).toHaveCount(0)
          expect(readWrites).toBe(before + 1)
          if (outcome === 'KEEP_RULES' && !isAuthor) await capture(p, 'read')
        }
        expect(scoreReads).toBe(0)
        const beforeReplay = await Promise.all(
          [context, a].map(
            async (c) => (await (await c.request.get(base + '/api/v1/notifications')).json()).data,
          ),
        )
        expect(await write(reviewer, decisionPath, body, 200, key)).toEqual(receipt)
        const afterReplay = await Promise.all(
          [context, a].map(
            async (c) => (await (await c.request.get(base + '/api/v1/notifications')).json()).data,
          ),
        )
        expect(afterReplay).toEqual(beforeReplay)
        for (const c of [reviewer, other]) {
          expect(
            (await (await c.request.get(base + '/api/v1/notifications')).json()).data.total,
          ).toBe(0)
          for (const path of [paths.received, paths.authored])
            expect(
              (await c.request.get(base + '/api/v1' + path.replace('/account', '/me'))).status(),
            ).toBe(404)
        }
        if (outcome === 'KEEP_RULES') {
          const denied = await other.newPage()
          await denied.goto(paths.received)
          await expect(
            denied.getByRole('heading', { name: '未找到可访问的资料', exact: true }),
          ).toBeVisible()
          expect(await denied.locator('body').innerText()).not.toContain(sharedNote)
          await capture(denied, 'unavailable')
          const guest = await browser.newPage({ baseURL: base })
          try {
            await guest.goto(paths.received)
            await expect(
              guest.getByRole('heading', { name: '登录后继续', exact: true }),
            ).toBeVisible()
            expect(await guest.locator('body').innerText()).not.toContain(sharedNote)
            await capture(guest, 'guest')
          } finally {
            await guest.close()
          }
        }
      } finally {
        await a.close()
        await reviewer.close()
        await other.close()
        if (f) cleanup(f.a, f.b, f.team)
        credentials.clear()
      }
    },
  )
}
