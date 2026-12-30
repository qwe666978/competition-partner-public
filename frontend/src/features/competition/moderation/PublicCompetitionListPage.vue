<script setup lang="ts">
import EventProgressNotice from '../progress/EventProgressNotice.vue'
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { ElButton } from 'element-plus'
import { ApiError } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { draftApi } from '../drafts/api'
import { discoveryApi } from '../discovery/api'
import PublicationSteps from '../../team/publish/PublicationSteps.vue'
import DiscoveryFilters from '../discovery/DiscoveryFilters.vue'
import { defaultFilters, filterQuery, readFilters, validateFilters } from '../discovery/search'
import { formatTime } from './actionKeys'
import { registrationText } from '../discovery/participation'
import { usePageRead } from './usePageRead'
import ReadState from './ReadState.vue'
const route = useRoute(),
  router = useRouter()
const active = computed(() => readFilters(route.query))
const form = ref(defaultFilters()),
  formError = ref('')
watch(
  () => route.query,
  () => {
    form.value = { ...active.value.filters }
    formError.value = ''
  },
  { immediate: true },
)
const categories = usePageRead(() => draftApi.categories())
const { data, loading, error, status, reload } = usePageRead(
  () => {
    if (active.value.error)
      throw new ApiError(400, { code: 'INVALID_FILTERS', message: active.value.error })
    return discoveryApi.list(active.value.filters)
  },
  { key: () => route.fullPath },
)
async function apply() {
  formError.value = validateFilters(form.value)
  if (formError.value) return
  const query = filterQuery({ ...form.value, page: 1 })
  if (JSON.stringify(query) === JSON.stringify(route.query)) await reload()
  else await router.push({ path: '/competitions', query })
}
async function reset() {
  form.value = defaultFilters()
  formError.value = ''
  if (!Object.keys(route.query).length) await reload()
  else await router.push('/competitions')
}
async function changePage(page: number) {
  await router.push({
    path: '/competitions',
    query: filterQuery({ ...active.value.filters, page }),
  })
}
</script>
<template>
  <div class="page-container account-page moderation-page">
    <div class="page-title-row">
      <div>
        <span class="eyebrow">发现赛事</span>
        <h1>已审赛事</h1>
        <p>仅展示允许公开的已审版本。平台审核不等于官方认证。</p>
      </div>
    </div>
    <PublicationSteps v-if="active.filters.teamCreatable === 'true' && !active.error" :step="1" />
    <form class="form-card discovery-search" @submit.prevent="apply">
      <DiscoveryFilters v-model="form" :categories="categories.data.value ?? []" />
      <p class="field-hint">
        可建队仅说明赛事允许发起团队，仍需核对个人资格和官方报名时间。地点按文字查找。
      </p>
      <FeedbackAlert :message="formError" />
      <div v-if="categories.error.value">
        <FeedbackAlert :message="categories.error.value" /><ElButton @click="categories.reload"
          >重新读取分类</ElButton
        >
      </div>
      <div class="discovery-actions">
        <ElButton type="primary" native-type="submit">搜索赛事</ElButton
        ><ElButton @click="reset">重置筛选</ElButton>
      </div>
    </form>
    <ReadState :loading="loading" :error="error" :status="status" @retry="reload"
      ><section class="form-card">
        <div v-if="!data?.items.length" class="empty-state">
          <h2>没有符合条件的公开赛事</h2>
          <p>可减少筛选条件或重置搜索。待审、暂停公开和未发布的内容不会出现在这里。</p>
        </div>
        <div v-else class="public-competition-list">
          <p v-if="active.filters.teamCreatable === 'true'" class="field-hint" role="status">
            只看可建队 · 共 {{ data.total }} 条。可以提前组队，官网报名以主办方为准。
          </p>
          <article v-for="item in data.items" :key="item.id">
            <h2>
              <RouterLink :to="`/competitions/${item.id}`">{{ item.title }}</RouterLink>
              <span v-if="item.teamCreationStatus === 'AVAILABLE'" class="team-ready">可建队</span>
            </h2>
            <p>
              {{ item.seriesName }} · {{ item.editionName }} · {{ item.scopeName ?? '无独立赛道' }}
            </p>
            <p>主办方：{{ item.organizer }}</p>
            <EventProgressNotice :value="item.eventProgress" />
            <p>
              {{
                registrationText(
                  item.registrationStatus,
                  item.registrationOpensAt,
                  item.registrationClosesAt,
                )
              }}
              · 报名截止：{{ formatTime(item.registrationClosesAt) }}
            </p>
            <p v-if="item.locationText">地点说明：{{ item.locationText }}</p>
            <small
              >平台审核：{{ formatTime(item.sourceVerifiedAt) }} · 第{{ item.revisionNo }}版</small
            >
          </article>
        </div>
        <p v-if="data" class="field-hint">
          时间状态计算于 {{ formatTime(data.evaluatedAt) }}，不保证官方系统当前开放。
        </p>
        <div v-if="data && (data.page > 1 || data.total > data.size)" class="draft-pagination">
          <ElButton :disabled="data.page <= 1" @click="changePage(data.page - 1)">上一页</ElButton
          ><span>第{{ data.page }}页 · 共{{ data.total }}条</span
          ><ElButton
            :disabled="data.page * data.size >= data.total"
            @click="changePage(data.page + 1)"
            >下一页</ElButton
          >
        </div>
      </section></ReadState
    >
  </div>
</template>
