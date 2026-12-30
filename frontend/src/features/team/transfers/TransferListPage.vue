<script setup lang="ts">
import { ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { ElButton } from 'element-plus'
import { transferApi, transferLabel } from './api'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { formatTime } from '../../competition/moderation/actionKeys'
import '../team.css'
const page = ref(1)
const { session, data, loading, error, status, reload, retry } = usePageRead(
  () => transferApi.list(page.value),
  { private: true, key: () => page.value },
)
watch([() => session.user?.id, () => session.authGeneration], () => {
  page.value = 1
})
</script>
<template>
  <div class="page-container account-page moderation-page captain-transfer-page">
    <div class="page-title-row">
      <div>
        <h1>队长转让记录</h1>
        <p>仅展示本人发起或收到的转让。发出意向不会更换队长，须由接收者明确接受。</p>
      </div>
      <ElButton :disabled="loading" @click="reload">刷新转让记录</ElButton>
    </div>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="retry"
      ><section class="form-card membership-content">
        <template v-if="!data?.items.length"
          ><h2>还没有转让记录</h2>
          <p>当前队长可从队内名单发起转让，原接收者可在这里查看并回应。</p>
        </template>
        <ol v-else class="membership-list">
          <li v-for="item in data.items" :key="item.id">
            <h2>
              <RouterLink :to="`/account/captain-transfers/${item.id}`"
                >团队 #{{ item.teamId }} · {{ transferLabel(item.state) }}</RouterLink
              >
            </h2>
            <p>
              {{ item.fromUserId === session.user?.id ? '本人发起' : '本人收到' }} · 发起
              {{ formatTime(item.createdAt) }}
            </p>
            <p>
              回应截止 {{ formatTime(item.expiresAt)
              }}<span v-if="item.state === 'PENDING' && item.deadlinePassed">
                · 已到期，不能接受</span
              ><span v-else-if="item.state === 'PENDING' && !item.contextValid">
                · 成员上下文已变化，不能接受</span
              >
            </p>
          </li>
        </ol>
        <div v-if="data && (data.page > 1 || data.total > data.size)" class="submission-pagination">
          <ElButton :disabled="page <= 1 || loading" @click="page--">上一页</ElButton
          ><span>第{{ data.page }}页 · 共{{ data.total }}条</span
          ><ElButton :disabled="page * data.size >= data.total || loading" @click="page++"
            >下一页</ElButton
          >
        </div>
      </section></ReadState
    >
  </div>
</template>
