<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import NavigationGroup from '../../components/NavigationGroup.vue'
import { parentPage, returnWithinSite } from '../../components/pageReturn'
import { esportsEnabled } from '../release/features'
import { accountSections } from './accountSections'
import { settingsTrail, settingsTree } from './settingsTree'

const route = useRoute()
const router = useRouter()
// App 按登录身份挂载此处，避免返回到上一个账号浏览的页面。
const firstPosition = router.options.history.state?.position
const paths = new Set(router.getRoutes().map((item) => item.path))
const modules = accountSections(paths).filter((item) => item.pages.length > 1)
const section = computed(() =>
  modules.find((item) => item.pages.some(([path]) => route.path === path)),
)
const groups = computed(() => settingsTree(paths, esportsEnabled.value))
const trail = computed(() => settingsTrail(groups.value, route))
// 分组只控制可见范围，选择分组本身不会跳页或触发离开表单。成功跳转后跟随实际页面。
const selected = ref('')
watch(
  () => route.fullPath,
  () => {
    selected.value = trail.value?.group ?? ''
  },
  { immediate: true },
)
const overview = computed(() => {
  if (!paths.has('/account/matching-setup') || route.path === '/account/matching-setup') return null
  if (trail.value?.group === '体育')
    return { path: '/account/matching-setup?area=sports', title: '体育匹配资料' }
  if (trail.value?.group === '电竞')
    return { path: '/account/matching-setup?area=esports', title: '电竞匹配资料' }
  if (trail.value?.group === '合作资料')
    return { path: '/account/matching-setup', title: '匹配资料与授权' }
  return null
})
const fallback = computed(() => {
  const parent = trail.value?.parent?.path ?? overview.value?.path
  if (section.value && section.value.entry !== route.path) return section.value.entry
  return parentPage(route.path, parent)
})
function goBack() {
  if (fallback.value) returnWithinSite(router, firstPosition, fallback.value)
}
</script>

<template>
  <div v-if="fallback" class="page-container page-tools" :class="{ 'account-shortcuts': trail }">
    <div class="tools-inner">
      <div class="return-line">
        <button class="page-back" type="button" @click="goBack">
          <svg width="18" height="18" viewBox="0 0 24 24" aria-hidden="true">
            <path
              d="M20 12H4m7-7-7 7 7 7"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              stroke-linecap="round"
              stroke-linejoin="round"
            />
          </svg>
          返回
        </button>
        <nav v-if="trail" class="settings-trail" aria-label="当前位置">
          <RouterLink v-if="route.path === '/account'" to="/">首页</RouterLink>
          <RouterLink v-else to="/account">个人中心</RouterLink>
          <RouterLink v-if="overview" :to="overview.path">{{ overview.title }}</RouterLink>
          <RouterLink v-if="trail.parent" :to="trail.parent.path">{{
            trail.parent.title
          }}</RouterLink>
          <span aria-current="page">{{
            route.path === '/account' ? '个人中心' : trail.current.title
          }}</span>
        </nav>
        <nav v-else-if="section" class="module-pages" :aria-label="section.title">
          <RouterLink to="/account">个人中心</RouterLink>
          <span>{{ section.title }}</span>
          <RouterLink
            v-for="[path, title] in section.pages"
            :key="path"
            :to="path"
            :aria-current="route.path === path ? 'page' : undefined"
            >{{ title }}</RouterLink
          >
        </nav>
      </div>
      <NavigationGroup v-if="trail" title="相关资料与隐私设置" name="profile-shortcuts">
        <nav aria-label="资料导航" class="settings-index">
          <div class="settings-sections" role="group" aria-label="选择设置分类">
            <button
              v-for="group in groups"
              :key="group.name"
              type="button"
              :aria-pressed="selected === group.name"
              @click="selected = group.name"
            >
              {{ group.name }}
            </button>
          </div>
          <div
            v-for="group in groups"
            :key="group.name"
            class="settings-row"
            v-show="selected === group.name"
          >
            <ul class="settings-roots">
              <li v-for="item in group.links" :key="item.path">
                <RouterLink :to="item.path" custom v-slot="{ href, navigate }">
                  <a
                    :href="href"
                    :aria-current="trail.current.path === item.path ? 'page' : undefined"
                    :class="{ 'parent-active': trail.parent?.path === item.path }"
                    @click="navigate"
                    >{{ item.title }}</a
                  >
                </RouterLink>
                <ul v-if="item.child" class="settings-children" :aria-label="item.title + '子项'">
                  <li>
                    <RouterLink :to="item.child.path" custom v-slot="{ href, navigate }">
                      <a
                        :href="href"
                        :aria-current="trail.current.path === item.child.path ? 'page' : undefined"
                        @click="navigate"
                        >{{ item.child.title }}</a
                      >
                    </RouterLink>
                  </li>
                </ul>
              </li>
            </ul>
          </div>
        </nav>
      </NavigationGroup>
    </div>
  </div>
</template>

<style scoped>
.page-tools {
  padding-top: 20px;
}
:global(.page-tools ~ .account-page > .page-title-row:first-child) {
  margin-top: 0;
}
/* 旧详情页已有路径提示。只在这两块相邻时共用一行，编辑向导等额外提示仍独占一行。 */
@media (min-width: 800px) {
  .page-tools:not(:has(nav)):has(+ .account-page > .breadcrumb:first-child) .return-line {
    position: absolute;
    left: 0;
    top: 0;
  }
  :global(.page-tools:not(:has(nav)) + .account-page:has(> .breadcrumb:first-child)) {
    padding-top: 0;
  }
  :global(.page-tools:not(:has(nav)) + .account-page > .breadcrumb:first-child) {
    align-items: center;
    flex-wrap: wrap;
    min-height: 42px;
    padding-left: 100px;
    color: #54667f;
    font-size: 13px;
  }
  :global(.page-tools:not(:has(nav)) + .account-page > .breadcrumb:first-child + .page-title-row) {
    margin-top: 20px;
  }
}
.tools-inner {
  position: relative;
}
.return-line,
.page-back,
.settings-trail {
  display: flex;
  align-items: center;
}
.return-line {
  min-height: 36px;
  gap: 18px;
}
.account-shortcuts .return-line {
  padding-right: 194px;
}
.page-back {
  gap: 6px;
  font: inherit;
  font-size: 14px;
  font-weight: 600;
  background: #fff;
  border: 1px solid #dce4f0;
  border-radius: 8px;
  color: #34455f;
  padding: 8px 14px 8px 11px;
  cursor: pointer;
  flex-shrink: 0;
}
.page-back:hover {
  color: var(--brand);
  border-color: #b2c1ff;
}
.settings-trail {
  gap: 10px;
  color: #64738c;
  font-size: 13px;
  flex-wrap: wrap;
}
.settings-trail :is(a, span) {
  display: inline-flex;
  align-items: center;
  gap: 10px;
}
.settings-trail > * + *::before {
  content: '';
  width: 5px;
  height: 5px;
  border: solid #93a1b8;
  border-width: 1px 1px 0 0;
  transform: rotate(45deg);
}
.settings-trail a:hover,
.settings-row a:hover {
  color: var(--brand);
}
.settings-trail span {
  color: #263953;
  font-weight: 600;
}
.module-pages,
.settings-sections {
  display: flex;
  align-items: center;
  gap: 4px;
  flex-wrap: wrap;
  font-size: 14px;
}
.module-pages span {
  margin: 0 10px 0 2px;
  padding-left: 14px;
  border-left: 1px solid #cdd7e6;
  color: #22334d;
  font-weight: 650;
}
.module-pages a,
.settings-sections button {
  padding: 8px 12px;
  line-height: 1.4;
  color: #415675;
  border-radius: 7px;
}
.module-pages a:first-child {
  padding-left: 0;
  font-size: 13px;
}
.module-pages a:hover,
.settings-sections button:hover {
  color: var(--brand);
}
.module-pages a[aria-current='page'],
.settings-sections button[aria-pressed='true'] {
  background: #e9efff;
  color: #2344be;
  font-weight: 600;
}
.settings-sections {
  padding: 9px 0;
  border-bottom: 1px solid var(--line);
}
.settings-sections button {
  font: inherit;
  border: 0;
  background: none;
  cursor: pointer;
}
.account-shortcuts :deep(.navigation-group) {
  border: none;
}
.account-shortcuts :deep(.navigation-group > summary) {
  position: absolute;
  top: 0;
  right: 0;
  display: flex;
  align-items: center;
  gap: 10px;
  min-height: 36px;
  padding: 7px 12px;
  border-radius: 8px;
  color: #405473;
  font-size: 14px;
  list-style: none;
}
.account-shortcuts :deep([open] > summary),
.account-shortcuts :deep(summary:hover) {
  color: var(--brand);
  background: #eaf0ff;
}
.account-shortcuts :deep(summary::after) {
  content: '';
  width: 7px;
  height: 7px;
  border: solid currentColor;
  border-width: 0 1.5px 1.5px 0;
  transform: translateY(-2px) rotate(45deg);
}
.account-shortcuts :deep([open] > summary::after) {
  transform: translateY(2px) rotate(225deg);
}
.account-shortcuts :deep(.navigation-group__items) {
  padding: 14px 0 0;
}
.settings-index {
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 12px;
  padding: 0 20px;
}
.settings-row {
  padding: 10px 0;
  font-size: 14px;
  line-height: 1.5;
}
.settings-row ul {
  list-style: none;
  padding: 0;
  margin: 0;
}
.settings-roots {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 6px;
}
.settings-row a {
  display: inline-block;
  color: #475973;
  padding: 5px 8px;
  border-radius: 6px;
  font-size: 14px;
  line-height: 1.5;
}
.settings-row .settings-children {
  padding-left: 20px;
  position: relative;
}
.settings-children::before {
  content: '';
  position: absolute;
  left: 12px;
  top: 2px;
  width: 7px;
  height: 11px;
  border: solid #b6c4d8;
  border-width: 0 0 1px 1px;
  border-bottom-left-radius: 3px;
}
.settings-children a {
  font-size: 13px;
  color: #61718b;
  padding: 4px 8px;
}
.settings-row a:hover {
  background: #f2f5ff;
}
.settings-row a.parent-active {
  color: var(--brand);
}
.settings-row a[aria-current] {
  background: #e9efff;
  color: #2344be;
  box-shadow: inset 0 -2px #4663dc;
}
@media (max-width: 1019px) {
  .settings-roots {
    grid-template-columns: repeat(4, minmax(0, 1fr));
  }
}
@media (max-width: 900px) {
  .settings-roots {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
  .module-pages {
    gap: 2px;
  }
  .module-pages a {
    padding-inline: 7px;
  }
}
@media print {
  .page-tools {
    display: none;
  }
}
</style>
