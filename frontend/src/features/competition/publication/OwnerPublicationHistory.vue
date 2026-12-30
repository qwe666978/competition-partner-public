<script setup lang="ts">
import { ref, watch } from 'vue'
import { ElButton } from 'element-plus'
import { publicationApi } from './api'
import { usePageRead } from '../moderation/usePageRead'
import ReadState from '../moderation/ReadState.vue'
import { formatTime, publicationLabel } from '../moderation/actionKeys'
const props = defineProps<{ id: string; refreshKey: number }>()
const page = ref(1)
watch(
  () => props.id,
  () => {
    page.value = 1
  },
)
const { data, loading, error, status, session, reload, retry } = usePageRead(
  () => publicationApi.ownerHistory(props.id, page.value),
  { private: true, key: () => `${props.id}:${props.refreshKey}:${page.value}` },
)
</script>
<template>
  <section class="form-card owner-publication-history" aria-label="本人赛事公开处理记录">
    <div class="page-title-row">
      <h2>公开处理记录</h2>
      <ElButton @click="reload">刷新处理记录</ElButton>
    </div>
    <p>仅本人可查看此处说明。归档不删除历史，解除归档后仍需重新提交并通过审核。</p>
    <ReadState
      :loading="loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="retry"
    >
      <p v-if="!data?.items.length">暂无公开处理记录。</p>
      <ol v-else>
        <li v-for="item in data.items" :key="item.version">
          <p>
            处理记录 #{{ item.version }} · {{ publicationLabel(item.fromStatus) }} →
            {{ publicationLabel(item.toStatus) }} · {{ formatTime(item.createdAt) }}
          </p>
          <p class="history-reason">{{ item.reason }}</p>
        </li>
      </ol>
      <div v-if="data && (data.page > 1 || data.total > data.size)" class="draft-pagination">
        <ElButton :disabled="page <= 1" @click="page--">上一页记录</ElButton
        ><span>第{{ data.page }}页 · 共{{ data.total }}条</span
        ><ElButton :disabled="data.page * data.size >= data.total" @click="page++"
          >下一页记录</ElButton
        >
      </div>
    </ReadState>
  </section>
</template>
<style scoped>
.owner-publication-history {
  margin-top: 24px;
}
.history-reason {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
</style>
