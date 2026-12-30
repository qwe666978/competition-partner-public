import { expect, type BrowserContext } from '@playwright/test'
import { randomUUID } from 'node:crypto'
import { account, write } from './experience-source'

export const syntheticPng = Buffer.from(
  'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=',
  'base64',
)
export const reviewConsent =
  '我明确授权本次所选版本、目标及材料供领取任务的审核员审阅（EVIDENCE_REVIEW_V1）'
export async function evidenceFixture(c: BrowserContext) {
  await account(c)
  const e = await write(
    c,
    '/me/experiences',
    {
      title: '合成审核经历（非真实）',
      categoryCode: 'TECHNOLOGY',
      roleText: '合成角色',
      resultText: '自述未核验',
      startDate: null,
      endDate: null,
    },
    'POST',
    201,
  )
  const csrf = (await (await c.request.get('/api/v1/auth/csrf')).json()).data
  const response = await c.request.post(`/api/v1/me/experiences/${e.id}/revisions/1/evidence`, {
    headers: { [csrf.headerName]: csrf.token, 'Idempotency-Key': randomUUID() },
    multipart: {
      metadata: {
        name: 'metadata.json',
        mimeType: 'application/json',
        buffer: Buffer.from('{"awardId":null}'),
      },
      file: { name: 'synthetic.png', mimeType: 'image/png', buffer: syntheticPng },
    },
  })
  expect(response.status()).toBe(200)
  return { id: e.id as string, file: (await response.json()).data.id as string }
}
