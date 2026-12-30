import { afterEach, expect, it, vi } from 'vitest'
import { http } from '../../../api/http'
import { publicRecruitmentApi } from './api'
import { skillCatalogApi } from './skillCatalogApi'
import { categoryCatalogApi } from './categoryCatalogApi'
it('public category catalog and both list requests use supported fields only', async () => {
  const get = vi.spyOn(http, 'get').mockResolvedValue({ data: { data: [] } })
  await categoryCatalogApi.list()
  expect(get).toHaveBeenLastCalledWith('/competition-categories')
  const filters = { categoryCode: 'ARTS', actorId: 'forged' }
  await publicRecruitmentApi.discover(1, filters)
  expect(get).toHaveBeenLastCalledWith('/teams', {
    params: { page: 1, size: 20, categoryCode: 'ARTS' },
  })
  await publicRecruitmentApi.list('21', 2, filters)
  expect(get).toHaveBeenLastCalledWith('/competitions/21/teams', {
    params: { page: 2, size: 20, categoryCode: 'ARTS' },
  })
})
afterEach(() => vi.restoreAllMocks())
it('forwards vacancy on both public lists without forwarding forged identities', async () => {
  const get = vi.spyOn(http, 'get').mockResolvedValue({ data: { data: [] } })
  await publicRecruitmentApi.discover(1, { vacancyOnly: 'true', actorId: 'forged' } as never)
  expect(get).toHaveBeenLastCalledWith('/teams', {
    params: { page: 1, size: 20, vacancyOnly: 'true' },
  })
  await publicRecruitmentApi.list('21', 2, { vacancyOnly: 'false' })
  expect(get).toHaveBeenLastCalledWith('/competitions/21/teams', {
    params: { page: 2, size: 20, vacancyOnly: 'false' },
  })
})
it('reads only the public dictionary and forwards skill IDs on both list APIs', async () => {
  const get = vi.spyOn(http, 'get').mockResolvedValue({ data: { data: [] } })
  await skillCatalogApi.list()
  expect(get).toHaveBeenLastCalledWith('/recruitment-skills')
  const filters = { skillId: '9223372036854775807', userId: 'forged' }
  await publicRecruitmentApi.discover(1, filters)
  expect(get).toHaveBeenLastCalledWith('/teams', {
    params: { page: 1, size: 20, skillId: '9223372036854775807' },
  })
  await publicRecruitmentApi.list('21', 1, filters)
  expect(get).toHaveBeenLastCalledWith('/competitions/21/teams', {
    params: { page: 1, size: 20, skillId: '9223372036854775807' },
  })
})
it('both lists forward positionQ but discard arbitrary identity fields', async () => {
  const get = vi.spyOn(http, 'get').mockResolvedValue({ data: { data: { items: [] } } })
  const filters = { positionQ: '%_!', actorId: 'forged' }
  await publicRecruitmentApi.discover(1, filters)
  expect(get).toHaveBeenLastCalledWith('/teams', {
    params: { page: 1, size: 20, positionQ: '%_!' },
  })
  await publicRecruitmentApi.list('21', 2, filters)
  expect(get).toHaveBeenLastCalledWith('/competitions/21/teams', {
    params: { page: 2, size: 20, positionQ: '%_!' },
  })
})
it('nationwide list uses the public endpoint and fixed pagination', async () => {
  const get = vi.spyOn(http, 'get').mockResolvedValue({ data: { data: { items: [] } } })
  await publicRecruitmentApi.discover(2)
  expect(get).toHaveBeenCalledWith('/teams', { params: { page: 2, size: 20 } })
})
it('nationwide discovery forwards only supported filters and never scope or identity', async () => {
  const get = vi.spyOn(http, 'get').mockResolvedValue({ data: { data: { items: [] } } })
  const filters = {
    q: '100%_!',
    cooperationMode: 'ONLINE',
    sort: 'DEADLINE_ASC',
    actorId: 'forged',
    scope: 'secret',
  }
  await publicRecruitmentApi.discover(1, filters)
  expect(get).toHaveBeenCalledWith('/teams', {
    params: { page: 1, size: 20, q: '100%_!', cooperationMode: 'ONLINE', sort: 'DEADLINE_ASC' },
  })
})
it('public list encodes the scope and sends only fixed pagination', async () => {
  const get = vi.spyOn(http, 'get').mockResolvedValue({ data: { data: { items: [] } } })
  await publicRecruitmentApi.list('21/x', 2)
  expect(get).toHaveBeenCalledWith('/competitions/21%2Fx/teams', { params: { page: 2, size: 20 } })
})
it('public detail does not request private flags, identity or audit data', async () => {
  const get = vi.spyOn(http, 'get').mockResolvedValue({ data: { data: {} } })
  await publicRecruitmentApi.detail('11/x')
  expect(get).toHaveBeenCalledWith('/teams/11%2Fx')
})

it('sends only the three supported search fields without operator flags', async () => {
  const get = vi.spyOn(http, 'get').mockResolvedValue({ data: { data: { items: [] } } })
  const filters = {
    q: '100%_!',
    cooperationMode: 'ONLINE',
    sort: 'DEADLINE_ASC',
    actorId: 'forged',
  }
  await publicRecruitmentApi.list('21', 1, filters)
  expect(get).toHaveBeenCalledWith('/competitions/21/teams', {
    params: { page: 1, size: 20, q: '100%_!', cooperationMode: 'ONLINE', sort: 'DEADLINE_ASC' },
  })
})
