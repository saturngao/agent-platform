import { describe, expect, it } from 'vitest'
import Cookies from 'js-cookie'

import {
  getLocalUser,
  getRemember,
  getToken,
  removeToken,
  setLocalUser,
  setRemember,
  setToken
} from '@/utils/auth'

describe('utils/auth', () => {
  describe('token storage', () => {
    it('writes token to both cookie and localStorage', () => {
      expect(setToken('test-token')).toBe('test-token')

      expect(Cookies.get('Admin-Token')).toBe('test-token')
      expect(localStorage.getItem('Admin-Token')).toBe('test-token')
    })

    it('reads token from cookie first and falls back to localStorage', () => {
      expect(getToken()).toBe('')

      localStorage.setItem('Admin-Token', 'local-token')
      expect(getToken()).toBe('local-token')

      Cookies.set('Admin-Token', 'cookie-token', { path: '/' })
      expect(getToken()).toBe('cookie-token')
    })

    it('removes token from both cookie and localStorage', () => {
      setToken('test-token')
      removeToken()

      expect(Cookies.get('Admin-Token')).toBeUndefined()
      expect(localStorage.getItem('Admin-Token')).toBeNull()
      expect(getToken()).toBe('')
    })
  })

  describe('remember-me storage', () => {
    it('stores and reads remembered username', () => {
      setRemember({ username: 'admin' })

      expect(getRemember()).toEqual({ username: 'admin' })
      expect(JSON.parse(localStorage.getItem('Admin-Remember'))).toEqual({ username: 'admin' })
    })

    it('falls back to empty object for malformed data', () => {
      localStorage.setItem('Admin-Remember', 'not-json')

      expect(getRemember()).toEqual({})
    })
  })

  describe('local user cache', () => {
    it('stores and reads local user', () => {
      const user = { userId: 1, nickname: '管理员' }
      setLocalUser(user)

      expect(getLocalUser()).toEqual(user)
    })

    it('clears local user when passed falsy value', () => {
      setLocalUser({ userId: 1 })
      setLocalUser(null)

      expect(getLocalUser()).toBeNull()
    })
  })
})
