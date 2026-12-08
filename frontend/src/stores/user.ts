import { defineStore } from 'pinia'
import { authApi, type LoginParams } from '@/api/auth'
import type { UserInfo } from '@/types/api'

interface UserState {
  token: string
  user: UserInfo | null
}

const TOKEN_KEY = 'inventory_token'
const USER_KEY = 'inventory_user'

function readStoredUser() {
  const raw = localStorage.getItem(USER_KEY)

  if (!raw) {
    return null
  }

  try {
    const user = JSON.parse(raw) as UserInfo
    // 旧登录缓存可能保留了初始化时错码的角色名，交由路由重新获取用户资料。
    if (user?.roleName && !/\p{Script=Han}/u.test(user.roleName)) return null
    return user
  } catch {
    return null
  }
}

export const useUserStore = defineStore('user', {
  state: (): UserState => ({
    token: localStorage.getItem(TOKEN_KEY) || '',
    user: readStoredUser()
  }),
  getters: {
    isLoggedIn: (state) => Boolean(state.token),
    roleId: (state) => {
      const roleId = state.user?.roleId

      if (roleId === undefined || roleId === null || roleId === '') {
        return undefined
      }

      const normalizedRoleId = Number(roleId)
      return Number.isFinite(normalizedRoleId) ? normalizedRoleId : undefined
    }
  },
  actions: {
    async login(params: LoginParams) {
      const result = await authApi.login(params)
      this.token = result.token
      this.user = result.user
      localStorage.setItem(TOKEN_KEY, result.token)
      localStorage.setItem(USER_KEY, JSON.stringify(result.user))
    },
    async loadCurrentUser() {
      const user = await authApi.me()
      this.user = user
      localStorage.setItem(USER_KEY, JSON.stringify(user))
    },
    logout() {
      this.token = ''
      this.user = null
      localStorage.removeItem(TOKEN_KEY)
      localStorage.removeItem(USER_KEY)
    }
  }
})
