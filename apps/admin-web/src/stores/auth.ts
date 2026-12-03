import { defineStore } from 'pinia'
import { http } from '@/shared/api/http'

export interface Me {
  id: number
  username: string
  displayName: string
  roles: string[]
  permissions: string[]
}

export const useAuthStore = defineStore('auth', {
  state: () => ({
    me: null as Me | null,
    loading: false
  }),
  getters: {
    isLoggedIn: (s) => s.me !== null,
    isSupervisor: (s) => s.me?.roles.includes('SUPERVISOR') ?? false,
    isAdmin: (s) => s.me?.roles.includes('ADMIN') ?? false,
    isCaregiver: (s) => s.me?.roles.includes('CAREGIVER') ?? false,
    homePath: (s) =>
      s.me?.roles.includes('SUPERVISOR') ? '/dashboard'
      : s.me?.roles.includes('CAREGIVER') ? '/my-tasks'
      : '/system'
  },
  actions: {
    async fetchMe() {
      this.loading = true
      try {
        this.me = await http.get<Me>('/auth/me')
      } catch {
        this.me = null
      } finally {
        this.loading = false
      }
      return this.me
    },
    async login(username: string, password: string) {
      this.me = await http.post<Me>('/auth/login', { username, password })
      return this.me
    },
    async logout() {
      try {
        await http.post('/auth/logout')
      } finally {
        this.me = null
      }
    },
    can(permission: string) {
      return this.me?.permissions.includes(permission) ?? false
    }
  }
})
