<script setup lang="ts">
import PublicationReturn from './features/team/publish/PublicationReturn.vue'
import NavigationGroup from './components/NavigationGroup.vue'
import { accountSections } from './features/user/accountSections'
import { provideNavigationState } from './components/navigationState'
import AccountSettingsNavigation from './features/user/AccountSettingsNavigation.vue'
import AssistantPanel from './features/assistant/AssistantPanel.vue'
import { offerExplanation } from './features/assistant/context'

import { computed, onMounted, onBeforeUnmount, ref, watch, provide } from 'vue'
import { useReminders } from './features/notification/reminders'
import { useUnreadStore } from './stores/unread'
import { RouterLink, RouterView, useRouter } from 'vue-router'
import { ElButton } from 'element-plus'
import { useSessionStore } from './stores/session'
import { errorMessage } from './api/http'
import FeedbackAlert from './components/FeedbackAlert.vue'

const session = useSessionStore()
provideNavigationState()
const panel = ref<InstanceType<typeof AssistantPanel>>()
provide(offerExplanation, (preview) => panel.value?.explain(preview))
const router = useRouter()
const sections = accountSections(new Set(router.getRoutes().map((r) => r.path)))
const currentSection = computed(() =>
  sections.find((s) => s.pages.some(([path]) => path === router.currentRoute.value.path)),
)
function sectionClass(entry: string) {
  return { 'nav-current': currentSection.value?.entry === entry }
}
const unread = useUnreadStore()
const reminders = useReminders()
function refreshReminders() {
  if (document.visibilityState !== 'hidden') void reminders.refresh()
}
function refreshUnread() {
  refreshReminders()
  if (router.currentRoute.value.path !== '/notifications') void unread.refresh()
}
watch(
  [() => session.user?.id, () => session.authGeneration, () => router.currentRoute.value.path],
  refreshUnread,
  { immediate: true },
)
// 只在站内活动时检查，不用后台轮询延长闲置会话。
onMounted(() => {
  globalThis.addEventListener('focus', refreshUnread)
  globalThis.addEventListener('pointerdown', refreshReminders)
  globalThis.addEventListener('keydown', refreshReminders)
})
onBeforeUnmount(() => {
  globalThis.removeEventListener('focus', refreshUnread)
  globalThis.removeEventListener('pointerdown', refreshReminders)
  globalThis.removeEventListener('keydown', refreshReminders)
})
const logoutError = ref('')
const loggingOut = ref(false)
const canReview = computed(
  () => session.user?.roles.some((role) => ['MODERATOR', 'ADMIN'].includes(role)) ?? false,
)
onMounted(() => session.restoreSession())

async function logout() {
  loggingOut.value = true
  logoutError.value = ''
  try {
    await session.logout()
    await router.push('/login')
  } catch (error) {
    logoutError.value = errorMessage(error)
  } finally {
    loggingOut.value = false
  }
}
</script>

<template>
  <a class="skip-link" href="#main-content">跳转到内容</a>
  <header class="site-header">
    <div class="header-inner">
      <RouterLink class="brand" to="/" aria-label="竞赛搭子首页">
        <span class="brand-symbol" aria-hidden="true"><span></span><span></span><span></span></span>
        <span>竞赛搭子<small>COMPETITION PARTNER</small></span>
      </RouterLink>
      <nav class="main-nav" aria-label="主导航">
        <RouterLink to="/" exact-active-class="nav-current">首页</RouterLink>
        <NavigationGroup title="竞赛信息" name="main-sections" top>
          <RouterLink to="/competitions" active-class="nav-current">已审赛事</RouterLink>
          <RouterLink
            to="/account/competition-favorites"
            active-class="nav-current"
            :class="sectionClass('/account/competition-favorites')"
            >我的赛事</RouterLink
          >
        </NavigationGroup>
        <NavigationGroup title="组队协作" name="main-sections" top>
          <RouterLink to="/teams" active-class="nav-current">寻找队伍</RouterLink>
          <RouterLink
            v-if="session.user"
            to="/account/teams"
            active-class="nav-current"
            :class="sectionClass('/account/teams')"
            >我的团队</RouterLink
          >
          <RouterLink
            v-if="session.user"
            to="/account/recommendations"
            active-class="nav-current"
            :class="sectionClass('/account/recommendations')"
            >岗位推荐</RouterLink
          >
          <RouterLink to="/account/matching-setup" active-class="nav-current">合作资料</RouterLink>
        </NavigationGroup>
        <NavigationGroup title="个人中心" name="main-sections" top>
          <RouterLink to="/account" active-class="nav-current">基本资料</RouterLink>
          <RouterLink to="/account/security" active-class="nav-current">账号安全</RouterLink>
          <RouterLink
            v-if="session.user"
            to="/account/experiences"
            active-class="nav-current"
            :class="sectionClass('/account/experiences')"
            >履历与评价</RouterLink
          >
        </NavigationGroup>
        <NavigationGroup v-if="canReview" title="审核管理" name="main-sections" top>
          <RouterLink to="/admin/overview" active-class="nav-current">审核工作台</RouterLink>
          <RouterLink to="/admin/evidence-review-tasks" active-class="nav-current"
            >材料审核</RouterLink
          >
        </NavigationGroup>
      </nav>
      <div class="header-actions">
        <template v-if="session.user">
          <RouterLink
            to="/notifications"
            class="notification-shortcut"
            :aria-label="unread.count ? '通知，未读 ' + unread.count + ' 条' : '通知'"
            title="站内通知"
          >
            <svg
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="1.7"
              stroke-linecap="round"
              stroke-linejoin="round"
              aria-hidden="true"
            >
              <path
                d="M6 9a6 6 0 0 1 12 0c0 5 2 6 2 8H4c0-2 2-3 2-8M10 20a2.5 2.5 0 0 0 4 0M12 2v1"
              />
            </svg>
            <span v-if="unread.count" aria-hidden="true">{{
              unread.count > 99 ? '99+' : unread.count
            }}</span>
          </RouterLink>
          <RouterLink class="user-link" to="/account">{{ session.user.nickname }}</RouterLink>
          <ElButton :loading="loggingOut" @click="logout">退出</ElButton>
        </template>
        <template v-else>
          <RouterLink to="/login" class="login-link">登录</RouterLink>
          <RouterLink to="/register" class="button-link primary small">创建账号</RouterLink>
        </template>
      </div>
    </div>
  </header>
  <div class="environment-note">
    <span class="status-dot"></span>
    <span>本地测试版 · 仅限成年用户 · 请勿填写真实敏感信息</span>
  </div>
  <main id="main-content" tabindex="-1">
    <div v-if="logoutError" class="global-feedback"><FeedbackAlert :message="logoutError" /></div>
    <AccountSettingsNavigation
      v-if="session.user"
      :key="session.user.id + ':' + session.authGeneration"
    />
    <PublicationReturn v-if="session.user" />
    <RouterView />
  </main>
  <footer class="site-footer">
    <span>竞赛搭子 · 为每一次合作找到可能</span>
    <span>平台审核 ≠ 官方认证 · 站内组队 ≠ 官方报名</span>
  </footer>
  <AssistantPanel ref="panel" />
</template>
