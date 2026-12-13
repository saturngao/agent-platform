import { afterEach } from 'vitest'
import Cookies from 'js-cookie'

afterEach(() => {
  localStorage.clear()
  sessionStorage.clear()
  Cookies.remove('Admin-Token', { path: '/' })
  Cookies.remove('Admin-Remember', { path: '/' })
  Cookies.remove('Admin-User', { path: '/' })
})
