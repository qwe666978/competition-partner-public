import assert from 'node:assert/strict'

// 由隔离验收的两个 Edge 场景调用。只走每组真实存在的链接，不触发表单按钮。
export async function checkDetailGroups(page, selector, expectedTitles) {
  const detail = page.url()
  assert(detail.startsWith('http://127.0.0.1:5182/account/'))
  const root = page.locator(selector)
  await root.first().waitFor()
  const fixed = await root.evaluate((el) => el.classList.contains('action-rows'))
  const groups = root.locator(fixed ? ':scope > div' : 'details.navigation-group')
  await groups.first().waitFor()
  const headings = groups.locator(fixed ? 'strong' : 'summary')
  const titles = async () => (await headings.allTextContents()).map((text) => text.trim())
  assert.deepEqual(await titles(), expectedTitles)
  for (const group of await groups.all()) {
    if (!fixed && (await group.getAttribute('open')) === null)
      await group.locator('summary').click()
  }
  const snapshot = () =>
    groups.evaluateAll((panels) =>
      panels.map((p) => ({
        open: p.getBoundingClientRect().height > 0 && (!p.matches('details') || p.open),
        links: Array.from(p.querySelectorAll('a'), (a) => a.getAttribute('href')),
      })),
    )
  const initial = await snapshot()
  assert(initial.every((item) => item.open && item.links.length > 0))
  const destinations = initial.flatMap((group) => group.links)
  assert.equal(new Set(destinations).size, destinations.length)
  const bad = []
  const response = (r) => {
    if (new URL(r.url()).pathname.startsWith('/api/') && r.status() >= 400)
      bad.push(new URL(r.url()).pathname + ' ' + r.status())
  }
  page.on('response', response)
  try {
    for (const path of destinations) {
      assert(path.startsWith('/account/'))
      const link = groups.locator('a[href="' + path + '"]')
      await link.click()
      await page.waitForURL(new URL(path, detail).href)
      await page.locator('main h1').first().waitFor()
      await page.waitForLoadState('networkidle')
      assert.equal(
        await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth),
        true,
        path,
      )
      await page.goBack()
      await page.waitForURL(detail)
      await groups.first().waitFor()
      assert.deepEqual(await snapshot(), initial, '子页返回后各组仍展开，入口不变化 ' + path)
      assert.deepEqual(await titles(), expectedTitles)
    }
    assert.deepEqual(bad, [])
  } finally {
    page.off('response', response)
  }
  return destinations.length
}
