<script setup lang="ts">
import { esportsEnabled } from '../../release/features'
import { setupLink } from '../../matching/setup/links'
import { computed, reactive, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { ElButton } from 'element-plus'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { formatTime } from '../../competition/moderation/actionKeys'
import { categories, sorts, filters, readCandidates } from './api'
import '../public/public.css'
import './candidates.css'
const route = useRoute(),
  router = useRouter()
const availableCategories = computed(() =>
  Object.fromEntries(
    Object.entries(categories).filter(([code]) => code !== 'ESPORTS' || esportsEnabled.value),
  ),
)
const draft = reactive({ sort: 'APPROVED_DESC', categoryCode: '' })
watch(
  () => route.fullPath,
  () => {
    draft.sort =
      typeof route.query.sort === 'string' && Object.hasOwn(sorts, route.query.sort)
        ? route.query.sort
        : 'APPROVED_DESC'
    draft.categoryCode =
      typeof route.query.categoryCode === 'string' &&
      Object.hasOwn(availableCategories.value, route.query.categoryCode)
        ? route.query.categoryCode
        : ''
  },
  { immediate: true },
)
const { session, data, loading, error, status, reload, retry } = usePageRead(
  () => readCandidates(filters(route.query)),
  { private: true, key: () => route.fullPath },
)
const query = computed(() => ({
  sort: draft.sort,
  ...(draft.categoryCode ? { categoryCode: draft.categoryCode } : {}),
}))
const appliedFilters = computed(() => {
  try {
    return filters(route.query)
  } catch {
    return null
  }
})
const appliedSummary = computed(() => {
  const input = appliedFilters.value
  return input
    ? `${input.categoryCode ? categories[input.categoryCode] : '知识与创作四类（默认）'} · ${sorts[input.sort]}`
    : ''
})
const sportsApplied = computed(() => appliedFilters.value?.categoryCode === 'SPORTS')
async function search() {
  if (loading.value) return
  const target = { path: '/account/matching-candidates', query: query.value }
  if (router.resolve(target).fullPath === route.fullPath) await reload()
  else await router.push(target)
}
async function next() {
  if (loading.value || !data.value?.nextCursor) return
  const input = filters(route.query)
  await router.push({
    path: route.path,
    query: {
      sort: input.sort,
      ...(input.categoryCode ? { categoryCode: input.categoryCode } : {}),
      cursor: data.value.nextCursor,
    },
  })
}
</script>
<template>
  <div class="page-container account-page moderation-page public-recruitment-page candidates-page">
    <div class="page-title-row">
      <div>
        <h1>本人待确认岗位</h1>
        <p>查看尚需本人及官方确认的岗位，继续了解你想加入的队伍。</p>
      </div>
      <ElButton v-if="session.user" :disabled="loading" @click="reload">重新读取本批岗位</ElButton>
    </div>
    <p class="candidate-disclosure">
      这里不是适配度排名，没有匹配分数或成功概率。列出岗位不代表符合全部资格、已入队或已完成官方报名。
    </p>
    <form
      v-if="session.user"
      class="recruitment-search"
      aria-label="岗位筛选"
      @submit.prevent="search"
    >
      <fieldset :disabled="loading">
        <legend>筛选岗位</legend>
        <div class="candidate-filters">
          <label for="candidate-category"
            >竞赛领域<select id="candidate-category" v-model="draft.categoryCode">
              <option value="">知识与创作四类（默认）</option>
              <option v-for="(label, code) in availableCategories" :key="code" :value="code">
                {{ label }}
              </option>
            </select></label
          >
          <label for="candidate-sort"
            >普通排序<select id="candidate-sort" v-model="draft.sort">
              <option v-for="(label, code) in sorts" :key="code" :value="code">{{ label }}</option>
            </select></label
          >
          <ElButton native-type="submit" type="primary">按条件从头读取</ElButton>
        </div>
      </fieldset>
    </form>
    <p v-if="session.user" class="candidate-disclosure">
      默认查看学术、科技、创业、艺术四类。<template v-if="esportsEnabled"
        >体育竞技和电竞请分别选择。电竞可按游戏、平台、区服、位置、赛季段位及训练要求核对。</template
      ><template v-else>体育竞技需单独选择。本地自用版暂不开放电竞。</template>
    </p>
    <p v-if="session.user && sportsApplied" class="candidate-disclosure" aria-label="体育列表范围">
      体育岗位按运动项目、场地、位置、水平和共同时间逐项核对；资料或授权不足仍需确认。异步合作条件尚未完整支持，列表不代表全体队员同时可用。
    </p>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="retry"
    >
      <section
        v-if="data"
        class="form-card candidate-results"
        aria-label="本批待确认岗位"
        aria-live="polite"
      >
        <h2>本批岗位</h2>
        <p>当前读取条件：{{ appliedSummary }}。修改筛选后，请点击“按条件从头读取”。</p>
        <p>{{ data.notice }}</p>
        <div v-if="!data.items.length" class="candidate-empty">
          <h3>{{ data.hasMore ? '本批没有可列出的岗位' : '本次未找到可列出的岗位' }}</h3>
          <p>
            {{
              data.hasMore
                ? '后面仍可能有岗位，请继续查看下一批。'
                : '可以调整领域、稍后从头读取，或使用普通招募浏览。'
            }}这不代表你没有参赛资格。
          </p>
        </div>
        <ol v-else class="candidate-list">
          <li
            v-for="item in data.items"
            :key="`${item.preview.teamId}/${item.preview.positionCode}`"
          >
            <h3>{{ item.positionTitle }}</h3>
            <p class="candidate-team">{{ item.teamName }}</p>
            <p>{{ item.preview.message }}</p>
            <p class="candidate-time">
              核对时间：{{ formatTime(item.preview.evaluatedAt) }} · 招募版本
              {{ item.preview.recruitmentVersion }}
            </p>
            <nav aria-label="岗位操作">
              <RouterLink :to="`/teams/${item.preview.teamId}`">查看招募详情</RouterLink
              ><RouterLink
                :to="{
                  path: `/teams/${item.preview.teamId}/positions/${encodeURIComponent(item.preview.positionCode)}/preview`,
                  query: { expectedRecruitmentVersion: item.preview.recruitmentVersion },
                }"
                >单岗位核对</RouterLink
              >
            </nav>
          </li>
        </ol>
        <ElButton v-if="data.hasMore" :disabled="loading" @click="next">继续查看下一批</ElButton>
        <p v-else role="status">已到末尾。公开招募有变化时，可按当前条件重新查询。</p>
      </section>
    </ReadState>
    <p v-if="status === 429" role="status">
      读取过于频繁，请等待约60秒后手动重试；页面不会自动重试。
    </p>
    <nav class="candidate-links" aria-label="岗位列表相关入口">
      <RouterLink
        v-if="session.user && route.query.cursor && appliedFilters"
        :to="{
          path: route.path,
          query: { categoryCode: appliedFilters.categoryCode, sort: appliedFilters.sort },
        }"
        >从头读取</RouterLink
      >
      <RouterLink to="/teams">普通招募浏览</RouterLink>
      <RouterLink v-if="session.user" :to="setupLink(appliedFilters?.categoryCode ?? '')"
        >匹配资料与授权</RouterLink
      >
    </nav>
    <p class="candidate-disclosure">
      实际申请仍需在招募详情中操作，服务器会重新校验；此页面不会发送申请或邀请。
    </p>
  </div>
</template>
