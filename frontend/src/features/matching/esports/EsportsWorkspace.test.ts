import { beforeEach, afterEach, expect, test, vi } from 'vitest'
import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { useSessionStore } from '../../../stores/session'
import { http } from '../../../api/http'
import { esportsEnabled } from '../../release/features'
import { parsePage } from '../recommendations/api'
import GameProfileForm from './GameProfileForm.vue'
import EsportsPermissions from './EsportsPermissions.vue'
import { describe, keys } from './api'
const global = { stubs: { RouterLink: RouterLinkStub } }
beforeEach(() => {
  setActivePinia(createPinia())
  useSessionStore().$patch({ user: { id: '21', roles: ['USER'] } })
})
afterEach(() => {
  vi.restoreAllMocks()
  esportsEnabled.value = false
})
test('电竞岗位分数必须来自已启用的模块和有足够覆盖的结果', () => {
  const row = {
    userId: null,
    teamId: '12',
    positionCode: 'MID',
    recruitmentVersion: 3,
    categoryCode: 'ESPORTS',
    teamName: '测试队',
    positionTitle: '测试岗位',
    status: 'RANKED',
    score: 95,
    coverage: 1,
    reasons: ['目标一致'],
    missing: [],
    confirmation: '确认',
    officialEligibility: '需核对',
    ruleVersion: 'v1',
    policyVersion: 'v1',
    evaluatedAt: 't',
    parts: [{ feature: 'Rank', known: true, weight: 0.2, contribution: 15 }],
  }
  const page = {
    items: [row],
    hasMore: false,
    nextCursor: null,
    evaluatedAt: 't',
    policyVersion: 'v1',
    notice: '说明',
  }
  expect(() => parsePage(page)).toThrow()
  esportsEnabled.value = true
  expect(parsePage(page).items[0]?.parts[0]?.feature).toBe('Rank')
  row.coverage = 0.59
  expect(() => parsePage(page)).toThrow()
  expect(
    describe({
      roleMode: 'SELECTED',
      role: '中路',
      roleId: '8',
      requiredRole: true,
      seasonId: '7',
      season: '春季',
      minTier: 1,
      maxTier: 2,
      targetTier: 2,
      tiers: ['一级', '二级'],
    }),
  ).toBe('必须担任中路 · 春季 · 一级 至 二级 · 目标 二级')
})
test('旧赛季资料仅显示历史，不把原序号选到本赛季', async () => {
  vi.spyOn(http, 'get').mockImplementation(async (path: string) => ({
    data: {
      data:
        path === '/me/game-profiles'
          ? [
              {
                context: {
                  gameId: '1',
                  game: '测试',
                  platform: '甲',
                  regionId: '3',
                  region: '东区',
                  selectable: true,
                },
                version: 2,
                current: false,
                roleMode: 'ANY',
                roles: [],
                seasonId: '4',
                season: '旧赛季',
                tierName: '四级',
                tier: 4,
              },
            ]
          : {
              gameId: '1',
              roles: [],
              seasons: [{ id: '5', name: '新赛季', tiers: ['甲', '乙', '丙', '丁'] }],
            },
    },
  }))
  const put = vi.spyOn(http, 'put').mockResolvedValue({})
  const w = mount(GameProfileForm, { global })
  await flushPromises()
  expect(w.text()).toContain('旧赛季 四级')
  const select = w.get('.fields label:nth-child(2) select')
  expect((select.element as globalThis.HTMLSelectElement).selectedIndex).toBe(0)
  await select.setValue('2')
  await w.get('form input[type=checkbox]').setValue(true)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(put).toHaveBeenCalledWith('/me/game-profiles/3', {
    expectedVersion: 2,
    confirmed: true,
    roleMode: 'ANY',
    roleIds: [],
    seasonId: '5',
    tier: 2,
  })
  useSessionStore().$patch({ user: null })
  await flushPromises()
  expect(w.text()).not.toContain('旧赛季')
  w.unmount()
})
test('撤销资料使用同时撤销对应摘要，重新确认后才可保存', async () => {
  const fields = Object.fromEntries(
    keys.map((k) => [
      k,
      {
        sourceVersion: k === 'ROLE' ? 0 : 3,
        canUse: k !== 'TIME',
        canShare: true,
        use: k === 'ROLE',
        share: k === 'ROLE',
      },
    ]),
  )
  vi.spyOn(http, 'get').mockResolvedValue({ data: { data: { fields, version: 2 } } })
  const put = vi.spyOn(http, 'put').mockResolvedValue({})
  const w = mount(EsportsPermissions, { global })
  await flushPromises()
  expect(w.get('[aria-label="训练时间用于推荐"]').attributes('disabled')).toBeDefined()
  await w.get('[aria-label="游戏位置用于推荐"]').setValue(false)
  expect(w.get('[aria-label="游戏位置队长可用摘要"]').attributes('disabled')).toBeDefined()
  await w.get('form').trigger('submit')
  expect(put).not.toHaveBeenCalled()
  await w.get('label.choice input').setValue(true)
  await w.get('form').trigger('submit')
  await flushPromises()
  expect(put).toHaveBeenCalledWith(
    '/me/game-permissions',
    expect.objectContaining({
      expectedVersion: 2,
      fields: expect.objectContaining({
        ROLE: { expectedSourceVersion: 0, use: false, share: false },
        GAME: { expectedSourceVersion: 3, use: false, share: false },
      }),
    }),
  )
  w.unmount()
})
