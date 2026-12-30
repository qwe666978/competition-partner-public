<script setup lang="ts">
import { useSettingsForm } from './useSettingsLeave'
import ProfileDestinations from './ProfileDestinations.vue'

import { computed, reactive, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { ElButton, ElInput, ElSkeleton } from 'element-plus'
import { ApiError, errorMessage } from '../../api/http'
import FeedbackAlert from '../../components/FeedbackAlert.vue'
import { useSessionStore } from '../../stores/session'

const session = useSessionStore()
const saving = ref(false)
const feedback = ref('')
const feedbackType = ref<'error' | 'success' | 'warning'>('error')
const fieldErrors = ref<Record<string, string>>({})
const form = reactive({
  nickname: '',
  school: '',
  major: '',
  cityCode: '',
  bio: '',
  background: '',
  expectedVersion: 0,
})
const initials = computed(() => session.user?.nickname.slice(0, 1) ?? '我')
const markSaved = useSettingsForm(
  () => saving.value,
  () => form,
)
function fillForm() {
  if (session.user) {
    const { nickname, school, major, cityCode, bio, background, version } = session.user
    Object.assign(form, {
      nickname,
      school: school ?? '',
      major: major ?? '',
      cityCode: cityCode ?? '',
      bio: bio ?? '',
      background: background ?? '',
      expectedVersion: version,
    })
    markSaved()
  }
}
watch(() => session.user, fillForm, { immediate: true })
const nullable = (value: string) => value.trim() || null

async function save() {
  if (!session.user || saving.value) return
  fieldErrors.value = {}
  feedback.value = ''
  if (!form.nickname.trim()) {
    fieldErrors.value.nickname = '请填写昵称。'
    return
  }
  saving.value = true
  try {
    await session.updateProfile({
      ...form,
      nickname: form.nickname.trim(),
      school: nullable(form.school),
      major: nullable(form.major),
      cityCode: nullable(form.cityCode),
      bio: nullable(form.bio),
      background: nullable(form.background),
    })
    feedbackType.value = 'success'
    feedback.value = '资料已保存，仅对你自己可见。'
  } catch (error) {
    feedbackType.value = 'error'
    feedback.value = errorMessage(error)
    if (error instanceof ApiError) {
      fieldErrors.value = error.details.fieldErrors ?? {}
      if (error.status === 409)
        feedback.value = '资料已在其他页面更新。请重新读取最新资料后再编辑，当前输入尚未保存。'
      if (error.status === 401)
        feedback.value = '登录已失效。请重新登录后保存资料，当前输入尚未保存。'
    }
  } finally {
    saving.value = false
  }
}
async function reload() {
  await session.restoreSession()
  if (!session.error) {
    fillForm()
    feedback.value = ''
  }
}
</script>

<template>
  <div class="page-container account-page">
    <div class="page-title-row">
      <div>
        <span class="eyebrow">我的空间</span>
        <h1>个人中心</h1>
        <p>每一次合作，从更了解彼此开始。</p>
      </div>
      <span class="privacy-badge"><span aria-hidden="true">◈</span> 默认私有</span>
    </div>
    <ElSkeleton
      v-if="!session.initialized || session.loading"
      :rows="8"
      animated
      class="form-card"
      aria-label="正在读取个人资料"
    />
    <section v-else-if="session.error" class="empty-state form-card">
      <h2>暂时无法读取资料</h2>
      <FeedbackAlert :message="session.error" /><ElButton type="primary" @click="reload"
        >重新加载</ElButton
      >
    </section>
    <section v-else-if="!session.user" class="empty-state form-card">
      <span class="empty-icon" aria-hidden="true">◉</span>
      <h2>登录后管理你的资料</h2>
      <p>个人资料仅向本人开放，请先登录。</p>
      <RouterLink to="/login" class="button-link primary">去登录</RouterLink>
    </section>
    <div v-else class="account-grid">
      <aside class="account-sidebar">
        <div class="identity-card">
          <div class="avatar">{{ initials }}</div>
          <h2>{{ session.user.nickname }}</h2>
          <span class="member-label">{{
            session.user.roles.includes('ADMIN')
              ? '管理员'
              : session.user.roles.includes('MODERATOR')
                ? '审核员'
                : '普通用户'
          }}</span>
        </div>
        <nav aria-label="个人中心导航">
          <ProfileDestinations />
        </nav>
      </aside>
      <section id="profile-form" class="form-card profile-card">
        <div class="profile-heading">
          <div>
            <h2>基本资料</h2>
            <p>让未来的队友认识你，学校和专业不是必填项。</p>
          </div>
          <span class="private-label">仅自己可见</span>
        </div>
        <FeedbackAlert
          v-if="!session.user.emailVerified"
          message="邮箱尚未核验。本地允许测试登录，正式服务尚未开放。"
          type="warning"
        />
        <FeedbackAlert :message="feedback" :type="feedbackType" />
        <form class="account-form" novalidate @submit.prevent="save">
          <div class="form-section-title">基本信息</div>
          <div class="field">
            <label for="profile-email">登录邮箱</label
            ><ElInput id="profile-email" :model-value="session.user.email" disabled /><small
              class="field-help"
              >当前版本不支持更换邮箱。</small
            >
          </div>
          <div class="field">
            <label for="profile-nickname">昵称 <span class="required">*</span></label
            ><ElInput
              id="profile-nickname"
              v-model="form.nickname"
              autocomplete="nickname"
              maxlength="40"
              :aria-invalid="!!fieldErrors.nickname"
            /><span v-if="fieldErrors.nickname" class="field-error">{{
              fieldErrors.nickname
            }}</span>
          </div>
          <div class="field">
            <label for="profile-background">职业或兴趣背景 <span class="optional">选填</span></label
            ><ElInput
              id="profile-background"
              v-model="form.background"
              maxlength="200"
              placeholder="例如：设计爱好者、在职工程师、自由职业者"
            /><span v-if="fieldErrors.background" class="field-error">{{
              fieldErrors.background
            }}</span>
          </div>
          <div class="form-row">
            <div class="field">
              <label for="profile-school">学校 <span class="optional">选填</span></label
              ><ElInput
                id="profile-school"
                v-model="form.school"
                maxlength="100"
                placeholder="不在校也可以留空"
              /><span v-if="fieldErrors.school" class="field-error">{{ fieldErrors.school }}</span>
            </div>
            <div class="field">
              <label for="profile-major">专业 <span class="optional">选填</span></label
              ><ElInput
                id="profile-major"
                v-model="form.major"
                maxlength="100"
                placeholder="你的专业或研究方向"
              /><span v-if="fieldErrors.major" class="field-error">{{ fieldErrors.major }}</span>
            </div>
          </div>
          <div class="field">
            <label for="profile-city">城市编码 <span class="optional">选填</span></label
            ><ElInput
              id="profile-city"
              v-model="form.cityCode"
              maxlength="20"
              placeholder="例如：110100；可暂时留空"
            /><small class="field-help">城市选择器尚未接入，请勿填写具体住址。</small
            ><span v-if="fieldErrors.cityCode" class="field-error">{{ fieldErrors.cityCode }}</span>
          </div>
          <div class="field">
            <label for="profile-bio">个人介绍 <span class="optional">选填</span></label
            ><ElInput
              id="profile-bio"
              v-model="form.bio"
              type="textarea"
              :rows="4"
              maxlength="500"
              show-word-limit
              placeholder="简单说说你感兴趣的领域，以及你愿意带来的经验。"
            /><small class="field-help">请勿填写手机号、精确位置或其他敏感信息。</small
            ><span v-if="fieldErrors.bio" class="field-error">{{ fieldErrors.bio }}</span>
          </div>
          <div class="form-actions">
            <ElButton type="primary" native-type="submit" :loading="saving">{{
              saving ? '正在保存…' : '保存资料'
            }}</ElButton
            ><ElButton :disabled="saving" @click="reload">重新读取资料</ElButton
            ><span>基本资料保持私有，公开履历需单独设置</span>
          </div>
        </form>
      </section>
    </div>
  </div>
</template>
