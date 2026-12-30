<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { useSessionStore } from '../../stores/session'
import { esportsEnabled } from '../release/features'
import { readCalendar, readActivity, deadlineText, type Calendar } from './overview'
import { usePageRead } from '../competition/moderation/usePageRead'
import HomeWorkspace from './HomeWorkspace.vue'
import { registrationText } from '../competition/discovery/participation'
import { defaultFilters, filterQuery } from '../competition/discovery/search'
import { domains } from '../resume/model'

const router = useRouter()
const session = useSessionStore()
const keyword = ref('')
const categories = computed(() =>
  Object.entries(domains).filter(
    ([code]) => code !== 'OTHER' && (code !== 'ESPORTS' || esportsEnabled.value),
  ),
)
const calendar = ref<Calendar>({ upcoming: [], asOf: '' })
const activity = usePageRead(readActivity)
const upcoming = computed(() =>
  calendar.value.upcoming.filter(
    (event) => esportsEnabled.value || event.categoryCode !== 'ESPORTS',
  ),
)
const latest = computed(() =>
  calendar.value.latest?.categoryCode === 'ESPORTS' && !esportsEnabled.value
    ? undefined
    : calendar.value.latest,
)
const deadlineListing = computed(() => ({
  path: '/competitions',
  query: filterQuery({
    ...defaultFilters(),
    sort: 'DEADLINE_ASC',
    closesFrom: calendar.value.asOf,
  }),
}))
const loading = ref(true)
const failed = ref(false)
const featured = computed(() => upcoming.value[0] ?? latest.value)
// 首页只有一个状态位。赛事已结束或已取消时，优先告知这一事实，
// 不按缺失或仍开放的报名时间推断赛事进度。详情页继续分别展示两种状态。
const featuredStatus = computed(() => {
  const item = featured.value
  if (item?.eventProgress === 'ENDED') return '赛事已结束'
  if (item?.eventProgress === 'CANCELLED') return '赛事已取消'
  return item
    ? registrationText(item.registrationStatus, item.registrationOpensAt, item.registrationClosesAt)
    : ''
})
const verified = computed(() => {
  const date = new Date(featured.value?.sourceVerifiedAt ?? '')
  return Number.isFinite(date.getTime()) ? date.toLocaleDateString('zh-CN') : ''
})

function search() {
  const query = filterQuery({ ...defaultFilters(), q: keyword.value })
  void router.push({ path: '/competitions', query })
}

let refresh: ReturnType<typeof globalThis.setTimeout> | undefined
let disposed = false
async function loadLatest() {
  globalThis.clearTimeout(refresh)
  loading.value = true
  failed.value = false
  try {
    const result = await readCalendar()
    if (disposed) return
    calendar.value = result
    const nearest = result.upcoming[0]
    if (nearest) {
      const remaining = Date.parse(nearest.registrationClosesAt ?? '') - Date.parse(result.asOf)
      if (remaining > 0)
        refresh = globalThis.setTimeout(loadLatest, Math.min(remaining + 50, 2147483647))
    }
  } catch {
    calendar.value = { upcoming: [], asOf: '' }
    failed.value = true
  } finally {
    loading.value = false
  }
}
onMounted(loadLatest)
onBeforeUnmount(() => {
  disposed = true
  globalThis.clearTimeout(refresh)
})
</script>

<template>
  <div class="page-container home-page">
    <section class="home-intro">
      <div>
        <h1>找到合适的比赛，<br /><span>遇见同频的队友。</span></h1>
        <p>查赛事、看招募，把每次合作记进自己的竞赛履历。</p>
        <form
          class="home-search"
          role="search"
          aria-label="搜索已审赛事"
          @submit.prevent="search()"
        >
          <svg
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="1.9"
            aria-hidden="true"
          >
            <circle cx="10.5" cy="10.5" r="7" />
            <path d="m16 16 5 5" stroke-linecap="round" />
          </svg>
          <input
            v-model="keyword"
            type="search"
            maxlength="100"
            aria-label="赛事关键词"
            placeholder="输入赛事名称或关键词"
          />
          <button type="submit" class="button-link primary">搜索赛事</button>
        </form>
        <nav class="home-domains" aria-label="按分类浏览赛事">
          <RouterLink
            v-for="[code, label] of categories"
            :key="code"
            :to="{ path: '/competitions', query: { categoryCode: code } }"
            >{{ label }}</RouterLink
          >
        </nav>
      </div>

      <section class="home-feature" aria-labelledby="featured-heading" :aria-busy="loading">
        <h2 id="featured-heading">{{ upcoming.length ? '下一场报名截止' : '最近核验的赛事' }}</h2>
        <p v-if="loading" role="status">正在读取已审赛事…</p>
        <div v-else-if="failed" role="alert">
          <p>暂时无法读取赛事，请检查本机服务。</p>
          <button type="button" @click="loadLatest">重新读取</button>
        </div>
        <template v-else-if="featured">
          <div class="home-feature-copy">
            <h3>{{ featured.title }}</h3>
            <p>
              {{
                featured.entryMode === 'TEAM'
                  ? '团队赛'
                  : featured.entryMode === 'INDIVIDUAL'
                    ? '个人赛'
                    : '参赛方式待核实'
              }}
              · {{ featured.organizer || featured.editionName }}
            </p>
          </div>
          <div class="home-feature-info">
            <span>{{ featuredStatus }}</span>
            <time v-if="upcoming.length" :datetime="featured.registrationClosesAt ?? undefined"
              >{{ deadlineText(featured) }} 截止（北京时间）</time
            >
            <span v-else-if="verified">{{ verified }} 核验</span>
          </div>
          <RouterLink class="home-feature-link" :to="'/competitions/' + featured.id">
            查看赛事详情
            <svg
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              aria-hidden="true"
            >
              <path d="M4 12h16M14 6l6 6-6 6" stroke-linecap="round" stroke-linejoin="round" />
            </svg>
          </RouterLink>
        </template>
        <template v-else>
          <p>暂时没有已公开的赛事。发现合适的比赛后，可以提交给本站审核。</p>
          <RouterLink to="/account/competition-drafts">提交赛事</RouterLink>
        </template>
      </section>
    </section>

    <HomeWorkspace v-if="session.user" :key="session.user.id + '/' + session.authGeneration" />
    <div class="home-board">
      <section aria-labelledby="calendar-heading">
        <div class="board-title">
          <h2 id="calendar-heading">报名截止日历</h2>
          <RouterLink v-if="calendar.asOf" :to="deadlineListing">按截止时间查看</RouterLink>
        </div>
        <p v-if="loading" role="status">正在读取截止时间…</p>
        <p v-else-if="failed || calendar.unavailable" role="status">
          暂时无法核对截止时间。<button type="button" @click="loadLatest">重试</button>
        </p>
        <ol v-else-if="upcoming.length" class="board-rows">
          <li v-for="item in upcoming" :key="item.id">
            <RouterLink :to="'/competitions/' + item.id">
              <time :datetime="item.registrationClosesAt ?? undefined">{{
                deadlineText(item)
              }}</time>
              <span
                >{{ item.title
                }}<small v-if="item.scopeName && !item.title.includes(item.scopeName)">
                  · {{ item.scopeName }}</small
                ></span
              >
            </RouterLink>
          </li>
        </ol>
        <p v-else>暂未找到有明确未来报名截止时间的赛事。</p>
        <p v-if="upcoming.length && !loading" class="board-hint">
          按北京时间列出，报名是否开放请核对赛事详情。
        </p>
      </section>
      <section aria-labelledby="activity-heading">
        <div class="board-title">
          <h2 id="activity-heading">正在招募的赛事</h2>
          <RouterLink to="/teams?vacancyOnly=true">查看空缺岗位</RouterLink>
        </div>
        <p v-if="activity.loading.value" role="status">正在读取公开招募…</p>
        <p v-else-if="activity.error.value" role="status">
          暂时无法核对公开招募。<button type="button" @click="activity.reload">重试</button>
        </p>
        <ol v-else-if="activity.data.value?.length" class="board-rows">
          <li v-for="item in activity.data.value" :key="item.scopeId">
            <RouterLink :to="'/competitions/' + item.scopeId + '/teams?vacancyOnly=true'">
              <span
                >{{ item.title
                }}<small v-if="item.scopeName && !item.title.includes(item.scopeName)">
                  · {{ item.scopeName }}</small
                ></span
              >
              <strong>{{ item.teamCount }} 支队伍</strong>
            </RouterLink>
          </li>
        </ol>
        <p v-else class="activity-empty">
          当前没有仍有空位的公开招募。<br />想自己发起招募，可以先<RouterLink
            to="/competitions?entryMode=TEAM"
            >查看团队赛事</RouterLink
          >。
        </p>
        <p v-if="activity.data.value?.length && !activity.error.value" class="board-hint">
          按同一赛道下有空位的公开队伍数排序，最多展示三项。
        </p>
      </section>
    </div>

    <nav id="current-scope" class="home-links" aria-label="常用功能">
      <section>
        <h2>竞赛信息</h2>
        <p>查看参赛要求，复制官网地址自行报名。</p>
        <RouterLink to="/competitions">查看已审赛事</RouterLink>
        <RouterLink to="/account/competition-favorites">我的收藏</RouterLink>
      </section>
      <section>
        <h2>组队协作</h2>
        <p>按合作条件查看推荐，参赛资格请向主办方确认。</p>
        <RouterLink to="/teams">寻找队伍</RouterLink>
        <RouterLink to="/account/recommendations">查看岗位推荐</RouterLink>
        <RouterLink to="/competitions?teamCreatable=true">发布招募</RouterLink>
      </section>
      <section>
        <h2>履历与评价</h2>
        <p>记录经历，选择公开字段，查看队友评价资格。</p>
        <RouterLink to="/account/experiences">我的经历</RouterLink>
        <RouterLink to="/account/reviews">合作评价</RouterLink>
      </section>
    </nav>
    <div class="home-notes">
      <p>仅限成年用户本机使用。建议登录后在账号安全中设置恢复码。</p>
      <RouterLink :to="session.user ? '/account' : '/register'">{{
        session.user ? '管理我的资料' : '创建我的账号'
      }}</RouterLink>
    </div>
  </div>
</template>

<style scoped src="./home.css"></style>
