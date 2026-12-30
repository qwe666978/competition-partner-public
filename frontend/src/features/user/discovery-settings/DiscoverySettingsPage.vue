<script setup lang="ts">
import { useSettingsLeave } from '../useSettingsLeave'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { ElButton, ElSkeleton } from 'element-plus'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { useSessionStore } from '../../../stores/session'
import { discoverySettingsApi, type DiscoverySettings } from './api'
import './discovery-settings.css'

const session = useSessionStore()
const state = ref<DiscoverySettings | null>(null)
const enabled = ref(false)
const confirmed = ref(false)
const loading = ref(false)
const saving = ref(false)
const loadError = ref('')
const feedback = ref('')
const saved = ref(false)
const blocked = ref(false)
const needsLogin = ref(false)
let generation = 0
onBeforeUnmount(() => generation++)
const disabled = computed(
  () => loading.value || saving.value || blocked.value || session.loading || !session.user,
)
const changed = computed(() => state.value !== null && enabled.value !== state.value.enabled)
useSettingsLeave(
  () => saving.value,
  () => changed.value,
)
const canSave = computed(() => changed.value && confirmed.value && !disabled.value)
function accept(data: DiscoverySettings) {
  state.value = data
  enabled.value = data.enabled
  confirmed.value = false
  // Only confirmed server responses update this one session field; unrelated profile edits stay intact.
  if (session.user) session.user.discoverable = data.enabled
}
async function load() {
  if (!session.user || loading.value || saving.value) return
  const token = generation
  loading.value = true
  loadError.value = ''
  saved.value = false
  feedback.value = ''
  try {
    const data = await discoverySettingsApi.read()
    if (token !== generation) return
    accept(data)
    blocked.value = false
    needsLogin.value = false
    feedback.value = ''
  } catch (error) {
    if (token !== generation) return
    loadError.value = errorMessage(error)
    blocked.value = true
    needsLogin.value = error instanceof ApiError && error.status === 401
  } finally {
    if (token === generation) loading.value = false
  }
}
watch(
  [() => session.user?.id, () => session.authGeneration],
  () => {
    generation++
    state.value = null
    enabled.value = false
    confirmed.value = false
    loading.value = false
    saving.value = false
    loadError.value = ''
    feedback.value = ''
    saved.value = false
    blocked.value = false
    needsLogin.value = false
    if (session.user) void load()
  },
  { immediate: true, flush: 'sync' },
)
watch(
  enabled,
  () => {
    confirmed.value = false
    saved.value = false
    feedback.value = ''
  },
  { flush: 'sync' },
)
async function retry() {
  if (session.user && !session.error) await load()
  else {
    await session.restoreSession()
    if (session.user && !session.error && !loading.value) await load()
  }
}
async function save() {
  if (!state.value || !canSave.value) return
  const token = generation
  const body = { expectedVersion: state.value.version, enabled: enabled.value }
  saving.value = true
  saved.value = false
  feedback.value = ''
  try {
    const data = await discoverySettingsApi.save(body)
    if (token !== generation) return
    accept(data)
    saved.value = true
    feedback.value = '被发现设置已保存。邀请接收、匹配字段授权和履历设置未改变。'
  } catch (error) {
    if (token !== generation) return
    confirmed.value = false
    blocked.value = !(error instanceof ApiError && error.status === 400)
    needsLogin.value = error instanceof ApiError && error.status === 401
    feedback.value = errorMessage(error)
    if (error instanceof ApiError && error.status === 409)
      feedback.value =
        '发现设置已在其他页面更新。本页选择已保留，尚未保存。请核对后读取服务器版本，再重新选择并确认。'
    else if (error instanceof ApiError && [401, 403, 429].includes(error.status))
      feedback.value += ' 本次保存被拒绝，请按提示处理后重新读取设置。页面不会自动重试保存。'
    else if (blocked.value)
      feedback.value += ' 本次结果尚未确认，请重新读取设置核对。页面不会自动重试保存。'
  } finally {
    if (token === generation) saving.value = false
  }
}
</script>

<template>
  <div class="page-container account-page discovery-settings-page">
    <div class="page-title-row">
      <div>
        <h1>被发现设置</h1>
        <p>自主决定是否允许未来的队长推荐发现你。</p>
      </div>
    </div>
    <ElSkeleton
      v-if="!session.initialized || session.loading || (loading && !state)"
      :rows="6"
      animated
      class="form-card"
      aria-label="正在读取被发现设置"
    />
    <section v-else-if="session.error" class="form-card empty-state">
      <h2>暂时无法确认登录状态</h2>
      <FeedbackAlert :message="session.error" /><ElButton @click="retry">重新加载</ElButton>
    </section>
    <section v-else-if="!session.user" class="form-card empty-state">
      <h2>登录后管理被发现设置</h2>
      <p>这里只管理当前登录账号的选择。</p>
      <RouterLink to="/login" class="button-link primary">去登录</RouterLink>
    </section>
    <section v-else-if="!state" class="form-card empty-state">
      <h2>暂时无法读取被发现设置</h2>
      <FeedbackAlert :message="loadError" />
      <RouterLink v-if="needsLogin" to="/login" class="text-link">重新登录</RouterLink
      ><ElButton v-else @click="retry">重新加载</ElButton>
    </section>
    <form v-else class="form-card discovery-settings-form" @submit.prevent="save">
      <h2>已保存状态：{{ state.enabled ? '允许被发现' : '不允许被发现' }}</h2>
      <p class="discovery-settings-note">
        新账号默认关闭。仅成年人可开启，其他年龄可关闭已有设置。
      </p>
      <p class="discovery-settings-note">
        此开关与邀请接收、匹配字段授权、履历公开分别管理。开启不会公开联系方式、原始周时段或证明材料，关闭不会移除已有队友或撤回已收到的邀请。
      </p>
      <p class="discovery-settings-note">
        进入队长推荐还需开启接收邀请，并通过拉黑、成员关系等检查。只有同时授权用于匹配和展示摘要的资料才参与对外评分。
      </p>
      <FeedbackAlert :message="loadError" />
      <FeedbackAlert :message="feedback" :type="saved ? 'success' : 'error'" />
      <RouterLink v-if="needsLogin" to="/login" class="text-link">登录已失效，重新登录</RouterLink>
      <fieldset :disabled="disabled" class="discovery-settings-controls">
        <legend>本页选择</legend>
        <label><input v-model="enabled" type="checkbox" />允许在队长推荐中被发现</label>
        <p v-if="changed" class="discovery-settings-draft">
          尚未保存：准备{{ enabled ? '开启' : '关闭' }}被发现。请确认后保存。
        </p>
        <label class="discovery-settings-confirm"
          ><input
            v-model="confirmed"
            type="checkbox"
            :disabled="!changed"
          />确认保存本次被发现设置</label
        >
      </fieldset>
      <div class="form-actions">
        <ElButton type="primary" native-type="submit" :disabled="!canSave" :loading="saving"
          >保存被发现设置</ElButton
        >
        <ElButton :disabled="loading || saving" @click="load"
          >读取服务器版本（放弃本页修改）</ElButton
        >
      </div>
      <p v-if="loading" role="status">正在读取服务器版本…</p>
      <p class="discovery-settings-note discovery-settings-footer">
        取消勾选后需保存才会关闭。保存失败时请先核对服务器结果，不要将本页选择当成已生效状态。
      </p>
      <div class="discovery-settings-links">
        <RouterLink to="/account/invitation-settings" class="text-link"
          >单独管理邀请接收设置</RouterLink
        >
        <RouterLink to="/account/matching-consent" class="text-link"
          >单独管理匹配字段授权</RouterLink
        >
      </div>
    </form>
  </div>
</template>
