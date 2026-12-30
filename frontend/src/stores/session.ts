import { defineStore } from 'pinia'
import { ref } from 'vue'
import { ApiError, clearCsrf, errorMessage } from '../api/http'
import { authApi } from '../features/auth/api'
import type { LoginRequest, ProfileUpdate, UserProfile } from '../features/auth/types'

export const useSessionStore = defineStore('session', () => {
  const user = ref<UserProfile | null>(null)
  const loading = ref(false)
  const initialized = ref(false)
  const error = ref('')
  const authGeneration = ref(0)

  function clearIfCurrent(userId: string, generation: number): boolean {
    if (user.value?.id !== userId || authGeneration.value !== generation) return false
    authGeneration.value++
    user.value = null
    error.value = ''
    loading.value = false
    initialized.value = true
    clearCsrf()
    return true
  }

  async function restoreSession() {
    const generation = authGeneration.value
    loading.value = true
    error.value = ''
    try {
      const profile = await authApi.me()
      if (authGeneration.value !== generation) return
      initialized.value = true
      loading.value = false
      if (user.value?.id !== profile.id) authGeneration.value++
      user.value = profile
    } catch (cause) {
      if (authGeneration.value !== generation) return
      if (cause instanceof ApiError && cause.status === 401) {
        if (user.value) clearIfCurrent(user.value.id, generation)
      } else error.value = errorMessage(cause)
    } finally {
      if (authGeneration.value === generation) {
        initialized.value = true
        loading.value = false
      }
    }
  }

  async function login(input: LoginRequest) {
    user.value = await authApi.login(input)
    authGeneration.value++
    error.value = ''
    initialized.value = true
    loading.value = false
  }

  async function logout() {
    const userId = user.value?.id
    const generation = authGeneration.value
    await authApi.logout()
    if (userId) clearIfCurrent(userId, generation)
  }

  async function updateProfile(input: ProfileUpdate) {
    const userId = user.value?.id
    const generation = authGeneration.value
    const profile = await authApi.updateProfile(input)
    if (user.value?.id === userId && authGeneration.value === generation) user.value = profile
  }

  return {
    user,
    loading,
    initialized,
    error,
    authGeneration,
    clearIfCurrent,
    restoreSession,
    login,
    logout,
    updateProfile,
  }
})
