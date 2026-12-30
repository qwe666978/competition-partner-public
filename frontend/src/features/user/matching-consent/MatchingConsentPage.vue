<script setup lang="ts">
import { useSettingsForm } from '../useSettingsLeave'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { ElButton, ElSkeleton } from 'element-plus'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { useSessionStore } from '../../../stores/session'
import { matchingConsentApi, type ConsentField, type MatchingConsent } from './api'
import './matching-consent.css'

const fields: { code: ConsentField; name: string; description: string }[] = [
  { code: 'SKILLS', name: '技能', description: '用于比较岗位需求与技能互补；展示仅限技能摘要。' },
  {
    code: 'COMMON_TIME',
    name: '共同时间',
    description: '用于计算可共同投入的时间；展示仅限共同时间摘要，不展示原始周时段。',
  },
  { code: 'GOALS', name: '合作目标', description: '用于比较合作目标；展示仅限目标摘要。' },
  {
    code: 'PREFERENCES',
    name: '合作偏好',
    description: '用于比较合作习惯与偏好；展示仅限偏好摘要。',
  },
]
const session = useSessionStore()
const form = ref<MatchingConsent | null>(null)
const loading = ref(false)
const saving = ref(false)
const loadError = ref('')
const feedback = ref('')
const saved = ref(false)
const blocked = ref(false)
const needsLogin = ref(false)
const markSaved = useSettingsForm(
  () => saving.value,
  () =>
    form.value && [form.value.useFields.slice().sort(), form.value.displayFields.slice().sort()],
)
let generation = 0
onBeforeUnmount(() => generation++)
const inconsistent = computed(
  () => form.value?.displayFields.some((field) => !form.value?.useFields.includes(field)) ?? false,
)
const disabled = computed(
  () => loading.value || saving.value || blocked.value || session.loading || !session.user,
)
const current = (token: number) => token === generation

async function load() {
  if (!session.user || loading.value || saving.value) return
  const token = generation
  loading.value = true
  loadError.value = ''
  try {
    const data = await matchingConsentApi.read()
    if (!current(token)) return
    form.value = data
    markSaved()
    feedback.value = ''
    saved.value = false
    blocked.value = false
    needsLogin.value = false
  } catch (error) {
    if (!current(token)) return
    loadError.value = errorMessage(error)
    // Retain the last selection, but never allow saving after a failed refresh.
    blocked.value = true
    needsLogin.value = error instanceof ApiError && error.status === 401
  } finally {
    if (current(token)) loading.value = false
  }
}
watch(
  [() => session.user?.id, () => session.authGeneration],
  () => {
    generation++
    form.value = null
    markSaved()
    loading.value = false
    saving.value = false
    blocked.value = false
    feedback.value = ''
    loadError.value = ''
    saved.value = false
    needsLogin.value = false
    if (session.user) void load()
  },
  // Invalidate pending responses immediately when the account or session changes.
  { immediate: true, flush: 'sync' },
)
async function retry() {
  if (session.user && !session.error) await load()
  else {
    await session.restoreSession()
    if (session.user && !session.error && !loading.value) await load()
  }
}
async function save() {
  if (!form.value || disabled.value || inconsistent.value) return
  const token = generation
  const { version, useFields, displayFields } = form.value
  saving.value = true
  saved.value = false
  feedback.value = ''
  try {
    const data = await matchingConsentApi.save({
      expectedVersion: version,
      useFields: [...useFields],
      displayFields: [...displayFields],
    })
    if (!current(token)) return
    form.value = data
    markSaved()
    saved.value = true
    feedback.value = '匹配字段授权已保存。发现、邀请接收和履历设置未改变。'
  } catch (error) {
    if (!current(token)) return
    needsLogin.value = error instanceof ApiError && error.status === 401
    blocked.value = !(error instanceof ApiError && error.status === 400)
    feedback.value = errorMessage(error)
    if (error instanceof ApiError && error.status === 409)
      feedback.value =
        '授权已在其他页面更新。本页选择已保留，尚未保存。请核对后读取服务器版本，再重新选择。'
    else if (blocked.value)
      feedback.value += ' 本次结果尚未确认，请重新读取服务器版本核对；页面不会自动重试保存。'
  } finally {
    if (current(token)) saving.value = false
  }
}
function edited() {
  saved.value = false
  feedback.value = ''
}
</script>

<template>
  <div class="page-container account-page consent-page">
    <div class="page-title-row">
      <div>
        <h1>匹配字段授权</h1>
        <p>决定哪些资料可用于匹配，以及哪些摘要可向潜在队友展示。</p>
      </div>
    </div>
    <ElSkeleton
      v-if="!session.initialized || session.loading || (loading && !form)"
      :rows="8"
      animated
      class="form-card"
      aria-label="正在读取匹配授权"
    />
    <section v-else-if="session.error" class="form-card empty-state">
      <h2>暂时无法确认登录状态</h2>
      <FeedbackAlert :message="session.error" />
      <ElButton @click="retry">重新加载</ElButton>
    </section>
    <section v-else-if="!session.user" class="form-card empty-state">
      <h2>登录后管理匹配授权</h2>
      <p>这里只管理当前登录账号的选择。</p>
      <RouterLink to="/login" class="button-link primary">去登录</RouterLink>
    </section>
    <section v-else-if="!form" class="form-card empty-state">
      <h2>暂时无法读取匹配授权</h2>
      <FeedbackAlert :message="loadError" />
      <RouterLink v-if="needsLogin" to="/login" class="text-link">重新登录</RouterLink>
      <ElButton v-else @click="retry">重新加载</ElButton>
    </section>
    <form v-else class="form-card consent-form" @submit.prevent="save">
      <p class="consent-note">
        默认全部关闭。使用与展示分别授权，展示必须同时允许使用。取消使用前，请先取消该类展示；修改后需保存才生效。
      </p>
      <p class="consent-note">
        仅成年人可开启授权，其他年龄仅可全部关闭。这里不会开启被发现、邀请接收或履历公开，也不公开联系方式或证明材料。本人推荐使用已授权的资料，队长推荐还需要对应的摘要展示授权。
      </p>
      <FeedbackAlert :message="loadError" />
      <FeedbackAlert :message="feedback" :type="saved ? 'success' : 'error'" />
      <p v-if="inconsistent" role="alert" class="consent-validation">
        有摘要展示尚未允许匹配使用。请取消对应展示，或重新允许使用，再保存。
      </p>
      <RouterLink v-if="needsLogin" to="/login" class="text-link">登录已失效，重新登录</RouterLink>
      <fieldset v-for="field in fields" :key="field.code" :disabled="disabled" class="consent-row">
        <legend>{{ field.name }}</legend>
        <p :id="`description-${field.code}`">{{ field.description }}</p>
        <div class="consent-choices">
          <label
            ><input
              v-model="form.useFields"
              :value="field.code"
              type="checkbox"
              :aria-describedby="`description-${field.code}`"
              @change="edited"
            />允许{{ field.name }}用于匹配</label
          >
          <label
            ><input
              v-model="form.displayFields"
              :value="field.code"
              type="checkbox"
              :aria-describedby="`description-${field.code}`"
              @change="edited"
            />允许展示{{ field.name }}摘要</label
          >
        </div>
      </fieldset>
      <div class="form-actions">
        <ElButton
          type="primary"
          native-type="submit"
          :loading="saving"
          :disabled="disabled || inconsistent"
          >保存匹配授权</ElButton
        >
        <ElButton :disabled="loading || saving" @click="load"
          >读取服务器版本（放弃本页修改）</ElButton
        >
      </div>
      <p v-if="loading" role="status">正在读取服务器版本…</p>
      <p class="consent-note consent-footer">
        关闭全部授权：取消以上所有勾选并保存。保存失败时请按提示核对服务器结果。
      </p>
      <RouterLink to="/account/invitation-settings" class="text-link"
        >单独管理邀请接收设置</RouterLink
      >
    </form>
  </div>
</template>
