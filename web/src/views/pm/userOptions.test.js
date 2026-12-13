import { describe, expect, it } from 'vitest'
import { buildUserNicknameResolver } from './userOptions'

describe('buildUserNicknameResolver', () => {
  const users = [
    { userId: 1, username: 'admin', nickname: '超级管理员' },
    { userId: 2, username: 'dev01', nickname: '' }
  ]

  it('resolves nickname by userId', () => {
    const resolve = buildUserNicknameResolver(users)
    expect(resolve(1)).toBe('超级管理员')
  })

  it('falls back to username when nickname is empty', () => {
    const resolve = buildUserNicknameResolver(users)
    expect(resolve(2)).toBe('dev01')
  })

  it('falls back to raw id text for unknown user', () => {
    const resolve = buildUserNicknameResolver(users)
    expect(resolve(99)).toBe('99')
  })

  it('returns empty string for null/blank ids', () => {
    const resolve = buildUserNicknameResolver(users)
    expect(resolve(null)).toBe('')
    expect(resolve('')).toBe('')
  })

  it('handles non-array input safely', () => {
    const resolve = buildUserNicknameResolver(null)
    expect(resolve(1)).toBe('1')
  })
})
