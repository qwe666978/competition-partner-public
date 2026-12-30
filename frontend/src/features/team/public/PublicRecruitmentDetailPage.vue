<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { publicRecruitmentApi } from './api'
import PublicRecruitmentContent from './PublicRecruitmentContent.vue'
import './public.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const { data, loading, error, status, reload } = usePageRead(
  () => publicRecruitmentApi.detail(id.value),
  { key: () => id.value },
)
</script>
<template>
  <div class="page-container account-page moderation-page public-recruitment-page">
    <div class="breadcrumb">
      <RouterLink to="/competitions">已审赛事</RouterLink><span>/</span><span>招募详情</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>招募详情</h1>
        <p>展示当前可浏览的已审版本，参赛资格仍须本人向主办方确认。</p>
      </div>
      <ElButton :disabled="loading" @click="reload">重新读取招募</ElButton>
    </div>
    <section
      v-if="!loading && status === 404"
      class="empty-state form-card public-recruitment-unavailable"
      role="status"
    >
      <h2>该招募当前不可浏览</h2>
      <p>该招募不存在或已不满足当前公开条件。本提示不代表官方报名或赛事结果。</p>
      <ElButton @click="reload">重新查看招募</ElButton
      ><RouterLink to="/competitions" class="text-link">返回已审赛事</RouterLink>
    </section>
    <ReadState v-else :loading="loading" :error="error" :status="status" @retry="reload">
      <PublicRecruitmentContent v-if="data" :recruitment="data" />
      <p v-if="data">
        <RouterLink :to="`/teams/${id}/apply`" class="button-link primary"
          >选择岗位并申请</RouterLink
        ><RouterLink
          :to="{ path: '/account/reports', query: { kind: 'TEAM', reference: id } }"
          class="text-link"
          >举报此招募</RouterLink
        >
      </p>
    </ReadState>
  </div>
</template>
