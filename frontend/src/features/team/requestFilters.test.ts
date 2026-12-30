import { expect, it } from 'vitest'
import { requestQuery, readRequestQuery } from './requestFilters'
it('defaults to all on page one', () => {
  expect(readRequestQuery({})).toEqual({ page: 1, status: 'ALL' })
  expect(requestQuery(1, 'ALL')).toEqual({})
})
it.each(['ALL', 'PENDING', 'OVERDUE', 'CLOSED'] as const)(
  'round-trips applied %s with pagination',
  (status) => {
    expect(readRequestQuery(requestQuery(2, status))).toEqual({ page: 2, status })
  },
)
it.each([
  { page: '' },
  { page: null },
  { page: ['1', '2'] },
  { page: '0' },
  { page: '01' },
  { page: '-1' },
  { page: '1.5' },
  { page: '2147483648' },
  { status: '' },
  { status: null },
  { status: ['ALL', 'CLOSED'] },
  { status: 'pending' },
  { status: 'UNKNOWN' },
  { status: 'toString' },
  { actor: '1' },
])('rejects ambiguous or invalid query %j', (query) => {
  expect(() => readRequestQuery(query)).toThrow('请重置条件')
})
