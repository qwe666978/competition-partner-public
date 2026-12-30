import { expect, test } from '@playwright/test'
import { createHash } from 'node:crypto'
import { readFile } from 'node:fs/promises'
import { account, freshMinute, write } from './helpers/experience-source'
test.use({ trace: 'off' })
const png = Buffer.from(
  'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=',
  'base64',
)
const content = {
  title: '合成材料经历（非真实）',
  categoryCode: 'TECHNOLOGY',
  roleText: '',
  resultText: '',
  startDate: null,
  endDate: null,
}
const confirm = '我确认上传到第 2 版，且材料仅自己可见'
async function setup(context: Parameters<typeof account>[0]) {
  await account(context)
  const e = await write(context, '/me/experiences', content, 'POST', 201)
  const awards = await write(context, `/me/experiences/${e.id}/awards`, {
    expectedVersion: 1,
    name: '合成材料关联奖项' + 'W'.repeat(80),
    levelText: '',
    awardedOn: null,
  })
  return { id: e.id, award: awards.awards[0].awardId as string }
}
test('real private upload bound to award downloads exact bytes and stays with the old version', async ({
  page,
  context,
  browser,
}) => {
  test.setTimeout(180000)
  await freshMinute()
  const f = await setup(context)
  await page.goto(`/account/experiences/${f.id}`)
  await page
    .getByRole('navigation', { name: '经历管理' })
    .getByRole('link', { name: '查看与上传', exact: true })
    .click()
  await expect(page).toHaveURL(
    new RegExp('/account/experiences/' + f.id + '/revisions/2/evidence$'),
  )
  await expect(page.getByText('本版本暂未关联材料。', { exact: true })).toBeVisible()
  await page
    .getByLabel('选择材料（必填）')
    .setInputFiles({ name: 'synthetic-proof.png', mimeType: 'image/png', buffer: png })
  await page.getByLabel('材料用途').selectOption(f.award)
  for (const width of [1440, 1280]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({
      path: `output/playwright/evidence-upload-${width}.png`,
      fullPage: true,
    })
  }
  await page.getByRole('checkbox', { name: confirm, exact: true }).check()
  await page.getByRole('button', { name: '上传私有材料', exact: true }).click()
  await expect(page.getByText('材料已上传到第 2 版，尚未提交审核。', { exact: true })).toBeVisible()
  const receipt = (
    await (await context.request.get(`/api/v1/me/experiences/${f.id}/revisions/2/evidence`)).json()
  ).data.files[0]
  expect(receipt.awardId).toBe(f.award)
  const wait = page.waitForEvent('download')
  await page.getByRole('button', { name: '下载本次材料', exact: true }).click()
  const download = await wait
  expect(download.suggestedFilename()).toBe(`evidence-${receipt.id}.png`)
  expect(await readFile((await download.path())!)).toEqual(png)
  await page.getByRole('button', { name: '重新读取材料', exact: true }).click()
  await expect(page.getByRole('button', { name: '下载材料 1', exact: true })).toBeVisible()
  await expect(page.getByText(/关联奖项：合成材料关联奖项/)).toBeVisible()
  for (const width of [1440, 1280]) {
    await page.setViewportSize({ width, height: 1000 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    await page.screenshot({ path: `output/playwright/evidence-list-${width}.png`, fullPage: true })
  }
  await write(
    context,
    `/me/experiences/${f.id}`,
    { expectedVersion: 2, content: { ...content, title: '合成内容新版' } },
    'PATCH',
  )
  await page.goto(`/account/experiences/${f.id}/revisions/3/evidence`)
  await expect(page.getByText('本版本暂未关联材料。', { exact: true })).toBeVisible()
  await page.goto(`/account/experiences/${f.id}/history`)
  await page.getByRole('link', { name: '查看或上传第 2 版私有材料', exact: true }).click()
  await expect(page.getByRole('button', { name: '下载材料 1', exact: true })).toBeVisible()
  const other = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
  try {
    await account(other)
    const p = await other.newPage()
    await p.goto(`/account/experiences/${f.id}/revisions/2/evidence`)
    await expect(p.getByText('未找到可访问的资料', { exact: true })).toBeVisible()
    expect(
      (
        await other.request.get(
          `/api/v1/me/experiences/${f.id}/revisions/2/evidence/${receipt.id}/download`,
        )
      ).status(),
    ).toBe(404)
  } finally {
    await other.close()
  }
})
test('real invalid content is rejected and lost upload receipt recovers original file key and target', async ({
  page,
  context,
}) => {
  test.setTimeout(240000)
  await freshMinute()
  const f = await setup(context)
  await page.goto(`/account/experiences/${f.id}/revisions/2/evidence`)
  await page.getByLabel('选择材料（必填）').setInputFiles({
    name: 'synthetic-fake.pdf',
    mimeType: 'application/pdf',
    buffer: Buffer.from('not an actual PDF'),
  })
  await page.getByRole('checkbox', { name: confirm, exact: true }).check()
  await page.getByRole('button', { name: '上传私有材料', exact: true }).click()
  await expect(page.getByText(/仅接受可解析的PDF/)).toBeVisible()
  expect(
    (
      await (
        await context.request.get(`/api/v1/me/experiences/${f.id}/revisions/2/evidence`)
      ).json()
    ).data.files,
  ).toHaveLength(0)
  await freshMinute()
  const seen: { key: string | undefined; version: number; id: string; fileHash: string }[] = []
  await page.route(`**/api/v1/me/experiences/${f.id}/revisions/2/evidence`, async (route) => {
    if (route.request().method() !== 'POST') return route.continue()
    const bytes = route.request().postDataBuffer()!
    expect(bytes.includes(png)).toBe(true)
    expect(bytes.toString('utf8')).toContain('{"awardId":null}')
    const response = await route.fetch()
    expect(response.status()).toBe(200)
    const result = (await response.json()).data
    seen.push({
      key: route.request().headers()['idempotency-key'],
      version: result.version,
      id: result.id,
      fileHash: createHash('sha256')
        .update(bytes.subarray(bytes.indexOf(png), bytes.indexOf(png) + png.length))
        .digest('hex'),
    })
    if (seen.length === 1) return route.abort('failed')
    return route.fulfill({ response })
  })
  await page
    .getByLabel('选择材料（必填）')
    .setInputFiles({ name: 'synthetic-recovery.png', mimeType: 'image/png', buffer: png })
  await page.getByRole('checkbox', { name: confirm, exact: true }).check()
  await page.getByRole('button', { name: '上传私有材料', exact: true }).click()
  await expect(page.getByText(/上传结果尚未确认/)).toBeVisible()
  await page.getByRole('button', { name: '重试原材料上传', exact: true }).click()
  await expect(page.getByText('材料已上传到第 2 版，尚未提交审核。', { exact: true })).toBeVisible()
  expect(seen).toHaveLength(2)
  expect(seen[0]!.key).toBeTruthy()
  expect(seen[1]).toEqual(seen[0])
  const current = (
    await (await context.request.get(`/api/v1/me/experiences/${f.id}/revisions/2/evidence`)).json()
  ).data
  expect(current.files).toHaveLength(1)
  expect(current.files[0].id).toBe(seen[0]!.id)
  expect(
    (await (await context.request.get(`/api/v1/me/experiences/${f.id}/revisions`)).json()).data
      .total,
  ).toBe(2)
  await freshMinute()
})
