<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { ElButton } from 'element-plus'
import { captainApplicationApi } from './captainApi'
import { applicationLabel } from './api'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { formatTime } from '../../competition/moderation/actionKeys'
import {
  requestStatuses,
  requestQuery,
  readRequestQuery,
  type RequestStatus,
} from '../requestFilters'
import '../team.css'
const route = useRoute(),
  router = useRouter(),
  team = computed(() => String(route.params.id ?? '')),
  applied = computed(() => {
    try {
      return readRequestQuery(route.query)
    } catch {
      return null
    }
  }),
  page = computed(() => applied.value?.page ?? 1),
  draftStatus = ref<RequestStatus>('ALL')
const { session, data, loading, error, status, reload, retry } = usePageRead(
  () => {
    const query = readRequestQuery(route.query)
    return captainApplicationApi.list(team.value, query.page, query.status)
  },
  { private: true, key: () => route.fullPath },
)
watch(
  () => route.fullPath,
  () => {
    draftStatus.value = applied.value?.status ?? 'ALL'
  },
  { immediate: true },
)
let hadIdentity = !!session.user
watch([() => session.user?.id, () => session.authGeneration], () => {
  if (!hadIdentity) {
    hadIdentity = !!session.user
    return
  }
  draftStatus.value = 'ALL'
  void router.replace({ path: route.path, query: {} })
})
async function navigate(nextPage: number, nextStatus: RequestStatus) {
  const target = { path: route.path, query: requestQuery(nextPage, nextStatus) }
  if (router.resolve(target).fullPath === route.fullPath) await reload()
  else await router.push(target)
}
async function reset() {
  draftStatus.value = 'ALL'
  await navigate(1, 'ALL')
}
</script>
<template>
  <div class="page-container account-page moderation-page">
    <div class="breadcrumb">
      <RouterLink :to="`/account/teams/${team}`">团队详情</RouterLink><span>/</span
      ><span>本队入队申请</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>本队入队申请</h1>
        <p>仅本队当前队长可查看。申请意向不占席位，批准时仍需重新检查全部入队条件。</p>
      </div>
      <ElButton :disabled="loading" @click="reload">刷新本队申请</ElButton>
    </div>
    <form
      class="captain-application-filters team-request-filters"
      @submit.prevent="navigate(1, draftStatus)"
    >
      <fieldset :disabled="loading || session.loading || !session.user">
        <legend>筛选本队申请</legend>
        <label for="captain-application-status">本队申请记录范围</label>
        <select id="captain-application-status" v-model="draftStatus">
          <option v-for="(label, value) in requestStatuses" :key="value" :value="value">
            {{ label }}
          </option>
        </select>
        <ElButton type="primary" native-type="submit">应用筛选</ElButton>
        <ElButton @click="reset">重置条件</ElButton>
      </fieldset>
      <p>截止已过只表示待处理意向过了截止时间，不会自动结案，也不能据此批准入队。</p>
    </form>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="retry"
      ><section class="form-card">
        <p v-if="applied">已应用：{{ requestStatuses[applied.status] }}</p>
        <template v-if="!data?.items.length"
          ><h2>
            {{ applied?.status !== 'ALL' || page > 1 ? '没有符合条件的申请' : '本页暂无申请' }}
          </h2>
          <p>未收到意向时保持空记录；申请者可从已审招募详情提交。</p></template
        >
        <ol v-else class="captain-application-list">
          <li v-for="item in data.items" :key="item.id">
            <h2>
              <RouterLink :to="`/account/teams/${team}/applications/${item.id}`"
                >申请 #{{ item.id }} · {{ item.positionTitle }}</RouterLink
              >
            </h2>
            <p>
              {{ applicationLabel(item.state)
              }}{{
                item.deadlinePassed && item.state === 'PENDING' ? ' · 截止已过，尚未自动结案' : ''
              }}
            </p>
            <p>
              已审内容版本 {{ item.recruitmentVersion }} · 提交 {{ formatTime(item.createdAt) }}
            </p>
          </li>
        </ol>
        <div v-if="data && (data.page > 1 || data.total > data.size)" class="draft-pagination">
          <ElButton
            :disabled="page <= 1 || loading"
            @click="navigate(page - 1, applied?.status ?? 'ALL')"
            >上一页</ElButton
          ><span>第{{ data.page }}页 · 共{{ data.total }}条</span
          ><ElButton
            :disabled="page * data.size >= data.total || loading"
            @click="navigate(page + 1, applied?.status ?? 'ALL')"
            >下一页</ElButton
          >
        </div>
      </section></ReadState
    >
  </div>
</template>
<style scoped>
.captain-application-list {
  padding-left: 24px;
}
.captain-application-list li {
  padding: 16px 0;
  overflow-wrap: anywhere;
}
</style>
