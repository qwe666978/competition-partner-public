<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { submissionApi } from './api'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import RecruitmentSnapshot from './RecruitmentSnapshot.vue'
import '../team.css'
const route = useRoute(),
  team = computed(() => String(route.params.id ?? '')),
  id = computed(() => String(route.params.submissionId ?? ''))
const { session, data, loading, error, status, reload, retry } = usePageRead(
  () => submissionApi.detail(team.value, id.value),
  { private: true, key: () => `${team.value}:${id.value}` },
)
</script>
<template>
  <div class="page-container account-page moderation-page">
    <div class="breadcrumb">
      <RouterLink :to="`/account/teams/${team}/submissions`">招募提交记录</RouterLink><span>/</span
      ><span>历史快照</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>招募提交快照 #{{ id }}</h1>
        <p>内容为提交时保存的版本，后续修改草稿不会更新此处。仅队长本人可查看。</p>
      </div>
      <ElButton :disabled="loading" @click="reload">重新读取快照</ElButton>
    </div>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="retry"
    >
      <RecruitmentSnapshot v-if="data" :snapshot="data" />
    </ReadState>
  </div>
</template>
