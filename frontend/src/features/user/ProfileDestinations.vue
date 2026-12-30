<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { useSessionStore } from '../../stores/session'
import { accountSections } from './accountSections'

const session = useSessionStore()
const paths = new Set(
  useRouter()
    .getRoutes()
    .map((route) => route.path),
)
const modules = computed(() =>
  accountSections(
    paths,
    session.user?.roles.some((role) => role === 'ADMIN' || role === 'MODERATOR'),
  ),
)
</script>

<template>
  <div class="profile-destinations">
    <RouterLink to="/account#profile-form" aria-current="page">
      <svg viewBox="0 0 24 24" aria-hidden="true">
        <circle cx="12" cy="8" r="3.5" />
        <path d="M5 20v-1a7 5 0 0 1 14 0v1" />
      </svg>
      基本资料
    </RouterLink>
    <RouterLink to="/account/security">
      <svg viewBox="0 0 24 24" aria-hidden="true">
        <path d="M12 3 4.5 6v5c0 5 3.5 8.3 7.5 10 4-1.7 7.5-5 7.5-10V6L12 3Z" />
        <path d="m9 12 2 2 4-4" />
      </svg>
      账号安全
    </RouterLink>
  </div>
  <ul class="account-modules">
    <li v-for="item in modules" :key="item.entry">
      <RouterLink :to="item.entry">
        <svg viewBox="0 0 24 24" aria-hidden="true"><path :d="item.icon" /></svg>
        {{ item.title }}
        <svg class="chevron" viewBox="0 0 24 24" aria-hidden="true"><path d="m9 6 6 6-6 6" /></svg>
      </RouterLink>
    </li>
  </ul>
</template>

<style scoped>
.profile-destinations {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 6px;
  border-bottom: 1px solid var(--line);
  padding-bottom: 12px;
}
.profile-destinations a {
  display: flex;
  gap: 7px;
  align-items: center;
  justify-content: center;
  min-height: 40px;
  padding: 6px 0;
  border-radius: 7px;
  font-size: 13px;
  font-weight: 600;
  color: #42536e;
}
.account-modules {
  padding: 8px 0 0;
  list-style: none;
  margin: 0;
}
.account-modules a {
  display: flex;
  align-items: center;
  gap: 12px;
  min-height: 43px;
  padding: 7px 12px;
  font-size: 14px;
  font-weight: 550;
  color: #344964;
  border-radius: 7px;
}
.chevron {
  margin-left: auto;
  color: #7587a0;
  width: 14px;
}
.account-modules a:hover,
.profile-destinations a:hover,
.profile-destinations a[aria-current] {
  background: #eaf0ff;
  color: var(--brand);
}
.account-modules a:hover svg {
  color: inherit;
}
svg {
  width: 17px;
  height: 17px;
  flex-shrink: 0;
  fill: none;
  stroke: currentColor;
  stroke-width: 1.7;
  stroke-linecap: round;
  stroke-linejoin: round;
}
</style>
