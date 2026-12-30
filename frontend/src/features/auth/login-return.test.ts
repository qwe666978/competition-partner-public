import { esportsEnabled } from '../release/features'
import { it, expect } from 'vitest'
import { afterLogin, loginQuery } from './login-return'

it('returns to an allowed personal entry without previous private query values', () => {
  expect(afterLogin({ next: '/account/reviews', team: '1', target: '42' })).toEqual({
    path: '/account/reviews',
    query: {},
  })
  expect(afterLogin({ next: '/account/experiences', id: 'example', cursor: 'private' })).toEqual({
    path: '/account/experiences',
    query: {},
  })
  expect(
    loginQuery('/account/recommendations', {
      scopeId: '25',
      categoryCode: 'SPORTS',
      sort: 'DEADLINE_ASC',
      candidateId: '3',
      cursor: 'old',
    }),
  ).toEqual({
    next: '/account/recommendations',
    scopeId: '25',
    categoryCode: 'SPORTS',
    sort: 'DEADLINE_ASC',
  })
  expect(afterLogin({ next: '/competitions/257', unknown: 'ignored' })).toEqual({
    path: '/competitions/257',
    query: {},
  })
})
it.each([
  'https://invalid.example',
  '//invalid.example',
  'javascript:alert(1)',
  '/competitions/0',
  '/competitions/9999999999999999999',
  '/competitions/2/../admin',
  '/account/teams/33/reviews/99',
  '/admin',
  '/account?redirect=evil',
  '/login',
  '/account/experiences/12',
  '/account%2Fexperiences',
])('never forwards untrusted or private paths %s', (next) => {
  expect(afterLogin({ next })).toEqual({ path: '/account' })
})
it('rejects duplicated next and invalid public filters', () => {
  expect(afterLogin({ next: ['/account', '/account/teams'] })).toEqual({ path: '/account' })
  expect(
    afterLogin({
      next: '/account/recommendations',
      categoryCode: 'ESPORTS',
      scopeId: 'invalid',
      sort: 'toString',
    }),
  ).toEqual({ path: '/account/recommendations', query: {} })
})

it('restores esports filtering only on enabled sites', () => {
  esportsEnabled.value = true
  try {
    expect(afterLogin({ next: '/account/recommendations', categoryCode: 'ESPORTS' })).toEqual({
      path: '/account/recommendations',
      query: { categoryCode: 'ESPORTS' },
    })
  } finally {
    esportsEnabled.value = false
  }
})
