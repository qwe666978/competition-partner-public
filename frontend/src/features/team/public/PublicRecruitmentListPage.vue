<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { ElButton } from 'element-plus'
import { ApiError } from '../../../api/http'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { formatTime } from '../../competition/moderation/actionKeys'
import ReadState from '../../competition/moderation/ReadState.vue'
import RecruitmentSkillFilter from './RecruitmentSkillFilter.vue'
import RecruitmentCategoryFilter from './RecruitmentCategoryFilter.vue'
import { publicRecruitmentApi } from './api'
import { cooperationLabel, readRecruitmentPage } from './display'
import './public.css'
import {
  emptyRecruitmentFilters,
  readRecruitmentFilters,
  recruitmentQuery,
  validateRecruitmentFilters,
} from './search'
const route = useRoute(),
  router = useRouter()
const nationwide = computed(() => route.name === 'public-team-discovery')
const scope = computed(() => String(route.params.id ?? ''))
const page = computed(() => readRecruitmentPage(route.query.page))
const applied = computed(() => readRecruitmentFilters(route.query))
const draft = reactive(emptyRecruitmentFilters()),
  formError = ref('')
watch(
  [scope, () => JSON.stringify(route.query)],
  () => {
    Object.assign(draft, applied.value.value)
    formError.value = ''
  },
  { immediate: true },
)
const filtered = computed(
  () =>
    !!applied.value.value.q.trim() ||
    !!applied.value.value.positionQ?.trim() ||
    !!applied.value.value.skillId ||
    !!applied.value.value.categoryCode ||
    applied.value.value.vacancyOnly === 'true' ||
    !!applied.value.value.cooperationMode,
)
const firstPage = computed(() => ({
  path: route.path,
  query: applied.value.error ? {} : recruitmentQuery(applied.value.value),
}))
const { data, loading, error, status, reload } = usePageRead(
  () => {
    if (page.value === null)
      return Promise.reject(
        new ApiError(400, { code: 'INVALID_PAGE', message: '页码应为1开始的整数，请返回第一页。' }),
      )
    if (applied.value.error)
      return Promise.reject(
        new ApiError(400, { code: 'INVALID_FILTER', message: applied.value.error }),
      )
    const filters = recruitmentQuery(applied.value.value)
    if (nationwide.value)
      return Object.keys(filters).length
        ? publicRecruitmentApi.discover(page.value, filters)
        : publicRecruitmentApi.discover(page.value)
    return Object.keys(filters).length
      ? publicRecruitmentApi.list(scope.value, page.value, filters)
      : publicRecruitmentApi.list(scope.value, page.value)
  },
  { key: () => route.fullPath },
)
function move(next: number) {
  if (loading.value) return
  void router.push({ path: route.path, query: recruitmentQuery(applied.value.value, next) })
}
async function search() {
  formError.value = validateRecruitmentFilters(draft)
  if (formError.value || loading.value) return
  const target = { path: route.path, query: recruitmentQuery(draft) }
  if (router.resolve(target).fullPath === route.fullPath) await reload()
  else await router.push(target)
}
async function reset() {
  if (loading.value) return
  Object.assign(draft, emptyRecruitmentFilters())
  formError.value = ''
  if (!Object.keys(route.query).length) await reload()
  else await router.push({ path: route.path, query: {} })
}
</script>
<template>
  <div class="page-container account-page moderation-page public-recruitment-page">
    <div class="breadcrumb">
      <template v-if="nationwide">
        <RouterLink to="/">首页</RouterLink><span>/</span><span>寻找队伍</span>
      </template>
      <template v-else>
        <RouterLink to="/competitions">已审赛事</RouterLink><span>/</span>
        <RouterLink :to="`/competitions/${scope}`">关联赛事</RouterLink><span>/</span>
        <span>队伍招募</span>
      </template>
    </div>
    <div class="page-title-row">
      <div>
        <h1>{{ nationwide ? '寻找队伍' : '队伍招募' }}</h1>
        <RouterLink v-if="nationwide" to="/account/matching-candidates"
          >查看本人待确认岗位</RouterLink
        >
        <p>
          {{
            nationwide
              ? '浏览全国各赛事的已审招募，找到想参与的合作。'
              : '在本赛事的已审招募中搜索，公开条件会随时间与成员变化。'
          }}
        </p>
      </div>
      <ElButton :disabled="loading" @click="reload">刷新招募列表</ElButton>
    </div>
    <p class="public-recruitment-note">
      站内成员数不是官方报名人数，浏览招募不代表已经入队。申请须经队长批准才建立站内成员关系。
    </p>
    <form class="recruitment-search" @submit.prevent="search" aria-label="招募搜索条件">
      <fieldset :disabled="loading">
        <legend>{{ nationwide ? '筛选全国招募' : '筛选本赛事招募' }}</legend>
        <div class="recruitment-search-fields">
          <label for="recruitment-query"
            >关键词（最多100字符）<input
              id="recruitment-query"
              v-model="draft.q"
              type="search"
              maxlength="200"
              aria-describedby="recruitment-query-help"
          /></label>
          <label for="recruitment-position"
            >岗位名称（最多100字符）<input
              id="recruitment-position"
              v-model="draft.positionQ"
              type="search"
              maxlength="200"
              aria-describedby="recruitment-query-help"
          /></label>
          <div>
            <label for="recruitment-mode">合作方式</label
            ><select id="recruitment-mode" v-model="draft.cooperationMode">
              <option value="">全部方式</option>
              <option value="ONLINE">线上</option>
              <option value="OFFLINE">线下</option>
              <option value="HYBRID">线上与线下</option>
            </select>
          </div>
          <div>
            <label for="recruitment-sort">排序</label
            ><select id="recruitment-sort" v-model="draft.sort">
              <option value="APPROVED_DESC">最近审核通过</option>
              <option value="DEADLINE_ASC">最近招募截止</option>
            </select>
          </div>
        </div>
        <div class="recruitment-dictionaries">
          <RecruitmentSkillFilter v-model="draft.skillId" />
          <RecruitmentCategoryFilter v-model="draft.categoryCode" />
        </div>
        <label class="recruitment-vacancy" for="recruitment-vacancy">
          <input
            id="recruitment-vacancy"
            v-model="draft.vacancyOnly"
            type="checkbox"
            true-value="true"
            false-value=""
            aria-describedby="recruitment-vacancy-help"
          />
          仅看有空缺岗位
        </label>
        <p id="recruitment-vacancy-help">
          按已审岗位目标和有效成员查询，队长占用岗位；与名称、技能组合时须同一岗位满足。空缺不预留席位，入队时仍需重新检查。
        </p>
        <p id="recruitment-query-help">
          关键词查已审队名或合作目标，岗位名称查已审岗位标题；特殊符号按普通文字匹配。岗位名称匹配不代表仍有空位或符合参赛资格。
        </p>
        <div class="recruitment-search-actions">
          <ElButton type="primary" native-type="submit" :disabled="loading">搜索招募</ElButton
          ><ElButton native-type="button" :disabled="loading" @click="reset">重置条件</ElButton>
        </div>
      </fieldset>
      <p v-if="formError" role="alert">{{ formError }}</p>
    </form>
    <section v-if="page === null" class="empty-state form-card" role="status">
      <h2>页码不正确</h2>
      <p>请使用从1开始的整数页码。</p>
      <RouterLink :to="firstPage" class="text-link" replace>返回第一页</RouterLink>
    </section>
    <section v-else-if="applied.error" class="empty-state form-card" role="alert">
      <h2>筛选参数不正确</h2>
      <p>{{ applied.error }}</p>
    </section>
    <ReadState v-else :loading="loading" :error="error" :status="status" @retry="reload">
      <section v-if="data" class="form-card">
        <p class="recruitment-applied" aria-live="polite">
          已应用：{{ applied.value.q.trim() || '全部关键词' }} · 分类：{{
            applied.value.categoryCode || '全部分类'
          }}
          · 技能：{{ applied.value.skillId ? `编号 ${applied.value.skillId}` : '全部技能标签' }} ·
          岗位：{{ applied.value.positionQ?.trim() || '全部岗位名称' }} ·
          {{ applied.value.vacancyOnly === 'true' ? '仅看有空缺岗位' : '不限岗位空缺' }}
          ·
          {{
            applied.value.cooperationMode
              ? cooperationLabel(applied.value.cooperationMode)
              : '全部方式'
          }}
          · {{ applied.value.sort === 'DEADLINE_ASC' ? '最近招募截止' : '最近审核通过' }}
        </p>
        <template v-if="!data.items.length">
          <h2>
            {{
              data.total ? '这一页暂无招募' : filtered ? '没有符合条件的招募' : '当前暂无可浏览招募'
            }}
          </h2>
          <p>
            {{
              nationwide
                ? '可尝试放宽关键词或合作方式，或稍后重新读取。公开条件会随赛事、团队及截止时间变化。'
                : '公开条件会随赛事、团队及截止时间变化。请返回赛事核对，或稍后重新读取。'
            }}
          </p>
          <RouterLink
            v-if="nationwide && !filtered && data.page === 1"
            to="/competitions"
            class="text-link"
            >浏览已审赛事</RouterLink
          >
          <RouterLink v-if="data.page > 1" :to="firstPage" class="text-link">返回第一页</RouterLink>
        </template>
        <ol v-else class="public-recruitment-list">
          <li v-for="team in data.items" :key="team.id">
            <h2>
              <RouterLink :to="`/teams/${team.id}`" class="public-recruitment-title">{{
                team.name
              }}</RouterLink>
            </h2>
            <p class="public-recruitment-preview">{{ team.goal }}</p>
            <p v-if="nationwide">
              <RouterLink
                :to="`/competitions/${team.scopeId}`"
                class="text-link"
                :aria-label="`查看${team.name}的关联赛事`"
                >查看关联赛事</RouterLink
              >
            </p>
            <p class="public-recruitment-meta">
              <span>站内有效成员 {{ team.memberCount }}/{{ team.capacity }} 人（含队长）</span>
              <span
                >{{ cooperationLabel(team.cooperationMode)
                }}<template v-if="team.cityText"> · {{ team.cityText }}</template></span
              >
            </p>
            <p>
              招募截止 {{ formatTime(team.recruitmentDeadline) }} · 平台审核通过
              {{ formatTime(team.approvedAt) }}
            </p>
          </li>
        </ol>
        <nav class="public-recruitment-pagination" aria-label="招募列表分页">
          <ElButton :disabled="loading || data.page <= 1" @click="move(data.page - 1)"
            >上一页</ElButton
          >
          <span aria-live="polite">第{{ data.page }}页 · 共{{ data.total }}条</span>
          <ElButton
            :disabled="loading || data.page * data.size >= data.total"
            @click="move(data.page + 1)"
            >下一页</ElButton
          >
        </nav>
      </section>
    </ReadState>
  </div>
</template>
