<script setup lang="ts">
import { ref } from 'vue'
import { RouterLink } from 'vue-router'
import { ElButton } from 'element-plus'
import { appealReviewApi } from './appealReviewApi'
import { usePageRead } from '../moderation/usePageRead'
import ReadState from '../moderation/ReadState.vue'
import { formatTime } from '../moderation/actionKeys'
const page = ref(1)
const { data, loading, error, status, session, reviewer, reload, retry } = usePageRead(
  () => appealReviewApi.queue(page.value),
  { private: true, reviewer: true, key: () => page.value },
)
</script>
<template>
  <div class="page-container account-page moderation-page">
    <div class="page-title-row">
      <div>
        <h1>归档申诉复核</h1>
        <p>仅独立审核员可查看和处理；申请人及原归档处理者被排除。支持申诉后仍须内容复审。</p>
      </div>
      <ElButton @click="reload">刷新申诉队列</ElButton>
    </div>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      :forbidden="!!session.user && !reviewer"
      @retry="retry"
    >
      <section class="form-card">
        <p v-if="!data?.items.length">暂无可独立复核的待处理申诉。</p>
        <ol v-else>
          <li v-for="item in data.items" :key="item.id">
            <RouterLink :to="`/admin/archive-appeals/${item.id}`"
              >复核申诉 #{{ item.id }}</RouterLink
            >
            <p>
              赛事 #{{ item.scopeId }} · 归档记录 #{{ item.archiveVersion }} ·
              {{ formatTime(item.createdAt) }}
            </p>
            <p>{{ item.archiveCurrent ? '当前归档仍有效' : '归档已变化，需要手动结束处理' }}</p>
          </li>
        </ol>
        <div v-if="data && (data.page > 1 || data.total > data.size)" class="draft-pagination">
          <ElButton :disabled="page <= 1" @click="page--">上一页</ElButton
          ><span>第{{ data.page }}页 · 共{{ data.total }}条</span
          ><ElButton :disabled="page * data.size >= data.total" @click="page++">下一页</ElButton>
        </div>
      </section>
    </ReadState>
  </div>
</template>
