import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import { loginApi, fetchMeApi, logoutApi } from '@/api/auth'
import { TOKEN_KEY } from '@/utils/request'

const USER_KEY = 'opsguard_user'
const MENUS_KEY = 'opsguard_menus'

export const useAuthStore = defineStore('auth', () => {
  const token = ref(localStorage.getItem(TOKEN_KEY) || '')
  const user = ref(safeParse(localStorage.getItem(USER_KEY), null))
  const menus = ref(safeParse(localStorage.getItem(MENUS_KEY), []))

  const isLoggedIn = computed(() => Boolean(token.value))
  const roles = computed(() => user.value?.roles || [])

  function hasRole(...requiredRoles) {
    return requiredRoles.some((r) => roles.value.includes(r))
  }

  async function login(credentials) {
    const data = await loginApi(credentials)
    token.value = data.token
    user.value = data.user
    menus.value = data.menus || []
    localStorage.setItem(TOKEN_KEY, data.token)
    localStorage.setItem(USER_KEY, JSON.stringify(data.user))
    localStorage.setItem(MENUS_KEY, JSON.stringify(menus.value))
    return data
  }

  async function refreshProfile() {
    if (!token.value) return
    const data = await fetchMeApi()
    user.value = data.user
    menus.value = data.menus || []
    localStorage.setItem(USER_KEY, JSON.stringify(data.user))
    localStorage.setItem(MENUS_KEY, JSON.stringify(menus.value))
  }

  async function logout() {
    try {
      if (token.value) {
        await logoutApi()
      }
    } catch {
      // 忽略网络错误，始终清理本地会话
    } finally {
      token.value = ''
      user.value = null
      menus.value = []
      localStorage.removeItem(TOKEN_KEY)
      localStorage.removeItem(USER_KEY)
      localStorage.removeItem(MENUS_KEY)
    }
  }

  return {
    token,
    user,
    menus,
    isLoggedIn,
    roles,
    hasRole,
    login,
    refreshProfile,
    logout
  }
})

function safeParse(str, fallback) {
  if (!str) return fallback
  try {
    return JSON.parse(str)
  } catch {
    return fallback
  }
}
