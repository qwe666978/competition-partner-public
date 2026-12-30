<script setup lang="ts">
import { RouterLink, useRoute } from 'vue-router'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { readPositions } from './api'
const route = useRoute()
const { session, data, loading, error, status, retry } = usePageRead(
  () => readPositions(String(route.params.id)),
  { private: true, key: () => route.fullPath },
)
</script>
<template>
  <main class="page-container account-page">
    <h1>选择招募岗位</h1>
    <p>只有当前队长可使用。岗位必须属于当前已审公开招募且仍有空缺。</p>
    <ReadState
      :loading="loading"
      :error="error"
      :status="status"
      :login="!session.user"
      @retry="retry"
    /><template v-if="data && !loading && !error"
      ><p v-if="!data.items.length">没有可推荐的有效空缺岗位。</p>
      <p v-for="item in data.items" :key="item.code">
        <RouterLink
          :to="{
            path: `/account/teams/${data.teamId}/recommendations/${item.code}`,
            query: { expectedRecruitmentVersion: item.recruitmentVersion },
          }"
          >{{ item.title }} · {{ item.code }}</RouterLink
        >
      </p></template
    >
  </main>
</template>
