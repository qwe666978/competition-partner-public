<script setup lang="ts">
import { ref } from 'vue'
import { RouterLink } from 'vue-router'
import { ElButton } from 'element-plus'
import { usePageRead } from '../moderation/usePageRead'
import ReadState from '../moderation/ReadState.vue'
import { publicationLabel } from '../moderation/actionKeys'
import { publicationApi } from './api'
const page = ref(1)
const { session, data, loading, error, status, reviewer, reload, retry } = usePageRead(
  () => publicationApi.list(page.value),
  { private: true, reviewer: true, key: () => page.value },
)
</script>
<template>
  <div class="page-container account-page moderation-page">
    <div class="page-title-row">
      <div>
        <h1>赛事公开管理</h1>
        <p>归档保留内容历史并停止公开；解除归档后仍需重新审核。不能处理自己的投稿。</p>
      </div>
      <ElButton @click="reload">刷新列表</ElButton>
    </div>
    <RouterLink to="/admin/competition-submissions" class="text-link">返回审核工作台</RouterLink>
    <ReadState
      :loading="loading || session.loading || !session.initialized"
      :login="!session.user && !session.error"
      :forbidden="!!session.user && !reviewer"
      :error="error || session.error"
      :status="status"
      @retry="retry"
    >
      <section class="form-card">
        <p v-if="!data?.items.length" class="empty-state">暂无可管理赛事</p>
        <ol v-else class="notification-list">
          <li v-for="item in data.items" :key="item.id">
            <h2>{{ item.title }}</h2>
            <p>{{ publicationLabel(item.publicationStatus) }}</p>
            <RouterLink :to="`/admin/competition-publication/${item.id}`" class="text-link"
              >管理公开 #{{ item.id }}</RouterLink
            >
          </li>
        </ol>
        <div v-if="data && (data.page > 1 || data.total > data.size)" class="draft-pagination">
          <ElButton :disabled="page <= 1" @click="page--">上一页</ElButton
          ><span>第{{ data.page }}页 · 共{{ data.total }}条</span
          ><ElButton :disabled="data.page * data.size >= data.total" @click="page++"
            >下一页</ElButton
          >
        </div>
      </section>
    </ReadState>
  </div>
</template>
