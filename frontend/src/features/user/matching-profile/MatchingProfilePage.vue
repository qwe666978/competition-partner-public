<script setup lang="ts">
import { useSettingsForm } from '../useSettingsLeave'
import { onBeforeUnmount, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { ElButton, ElSkeleton } from 'element-plus'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { useSessionStore } from '../../../stores/session'
import { matchingProfileApi } from './api'
import type { MatchingProfileForm, MatchingProfileUpdate, ProfileOptions } from './types'
import { toForm, validateMatchingProfile } from './validation'
import SkillsEditor from './SkillsEditor.vue'
import AvailabilityEditor from './AvailabilityEditor.vue'
import PreferencesEditor from './PreferencesEditor.vue'

const session = useSessionStore()
const options = ref<ProfileOptions | null>(null)
const form = ref<MatchingProfileForm | null>(null)
const loading = ref(false)
const saving = ref(false)
const loadError = ref('')
const feedback = ref('')
const success = ref(false)
const validationErrors = ref<string[]>([])
const conflict = ref(false)
const needsLogin = ref(false)
const markSaved = useSettingsForm(
  () => saving.value,
  () => form.value,
)
let identityGeneration = 0
const isCurrent = (generation: number, userId: string) =>
  generation === identityGeneration && session.user?.id === userId
onBeforeUnmount(() => identityGeneration++)

async function load() {
  if (!session.user || loading.value) return
  const userId = session.user.id
  const generation = identityGeneration
  loading.value = true
  loadError.value = ''
  try {
    const [readOptions, profile] = await Promise.all([
      matchingProfileApi.options(),
      matchingProfileApi.read(),
    ])
    if (!isCurrent(generation, userId)) return
    options.value = readOptions
    form.value = toForm(profile)
    markSaved()
    validationErrors.value = []
    feedback.value = ''
    conflict.value = false
    needsLogin.value = false
  } catch (error) {
    if (!isCurrent(generation, userId)) return
    loadError.value = errorMessage(error)
    needsLogin.value = error instanceof ApiError && error.status === 401
  } finally {
    if (isCurrent(generation, userId)) loading.value = false
  }
}
watch(
  () => session.user?.id,
  (userId) => {
    identityGeneration++
    form.value = null
    markSaved()
    options.value = null
    loading.value = false
    saving.value = false
    loadError.value = ''
    feedback.value = ''
    success.value = false
    validationErrors.value = []
    conflict.value = false
    needsLogin.value = false
    if (userId) void load()
  },
  { immediate: true },
)

async function reload() {
  if (session.user) await load()
  else await session.restoreSession()
}
async function save() {
  if (!session.user || !form.value || saving.value || conflict.value) return
  const userId = session.user.id
  const generation = identityGeneration
  success.value = false
  feedback.value = ''
  validationErrors.value = validateMatchingProfile(form.value)
  if (validationErrors.value.length) return
  saving.value = true
  try {
    // Validation above guarantees complete time fields; the service still checks every rule.
    const saved = await matchingProfileApi.save({
      ...form.value,
      timeZone: form.value.timeZone.trim(),
    } as MatchingProfileUpdate)
    if (!isCurrent(generation, userId)) return
    form.value = toForm(saved)
    markSaved()
    success.value = true
    feedback.value = '技能、时间与合作偏好已保存，仅自己可见。'
  } catch (error) {
    if (!isCurrent(generation, userId)) return
    feedback.value = errorMessage(error)
    if (error instanceof ApiError) {
      conflict.value = error.status === 409
      needsLogin.value = error.status === 401
      if (conflict.value)
        feedback.value =
          '资料已在其他页面更新。本页输入已保留，尚未保存。请先核对并复制需要保留的内容，再手动读取服务器版本。'
      const fields = Object.values(error.details.fieldErrors ?? {})
      validationErrors.value = [...new Set(fields)]
    }
  } finally {
    if (isCurrent(generation, userId)) saving.value = false
  }
}
</script>

<template>
  <div class="page-container account-page matching-page">
    <div class="page-title-row">
      <div>
        <span class="eyebrow">为未来合作做好准备</span>
        <h1>技能与合作资料</h1>
        <p>如实记录你擅长的内容，以及愿意共同投入的时间。</p>
      </div>
      <span class="privacy-badge">仅自己可见</span>
    </div>
    <ElSkeleton
      v-if="!session.initialized || session.loading || loading"
      :rows="8"
      animated
      class="form-card"
      aria-label="正在读取合作资料"
    />
    <section v-else-if="session.error" class="empty-state form-card">
      <h2>暂时无法确认登录状态</h2>
      <FeedbackAlert :message="session.error" /><ElButton type="primary" @click="reload"
        >重新加载</ElButton
      >
    </section>
    <section v-else-if="!session.user || (needsLogin && !form)" class="empty-state form-card">
      <h2>登录后填写合作资料</h2>
      <p>技能和时间资料仅向本人开放。</p>
      <RouterLink to="/login" class="button-link primary">去登录</RouterLink>
    </section>
    <section v-else-if="!form || !options" class="empty-state form-card">
      <h2>暂时无法读取合作资料</h2>
      <FeedbackAlert :message="loadError" /><ElButton type="primary" @click="reload"
        >重新加载</ElButton
      >
    </section>
    <form v-else class="form-card matching-form" novalidate @submit.prevent="save">
      <p class="matching-disclosure">
        保存资料不会改变队伍关系。请在<RouterLink to="/account/matching-consent"
          >字段授权</RouterLink
        >选择允许使用的内容，再查看<RouterLink to="/account/recommendations">岗位推荐</RouterLink
        >。专项资料在个人中心分别填写。
      </p>
      <FeedbackAlert :message="loadError" />
      <FeedbackAlert :message="feedback" :type="success ? 'success' : 'error'" />
      <ul v-if="validationErrors.length" role="alert" class="validation-list">
        <li v-for="message in validationErrors" :key="message">{{ message }}</li>
      </ul>
      <RouterLink v-if="needsLogin" to="/login" class="text-link">登录已失效，重新登录</RouterLink>
      <SkillsEditor v-model="form.skills" :options="options" :disabled="saving" />
      <AvailabilityEditor v-model="form.availability" :disabled="saving" />
      <PreferencesEditor v-model="form" :options="options" :disabled="saving" />
      <div class="form-actions">
        <ElButton
          type="primary"
          native-type="submit"
          :loading="saving"
          :disabled="conflict || needsLogin"
          >{{ saving ? '正在保存…' : '保存合作资料' }}</ElButton
        ><ElButton :disabled="saving" @click="reload">读取服务器版本（放弃本页修改）</ElButton
        ><span>空列表会保存为空，不补造技能或空闲时间</span>
      </div>
    </form>
  </div>
</template>
