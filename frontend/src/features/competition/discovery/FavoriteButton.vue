<script setup lang="ts">
import { watch, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { loginQuery } from '../../auth/login-return'
import { ElButton } from 'element-plus'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { usePageRead } from '../moderation/usePageRead'
import { discoveryApi } from './api'

const props = defineProps<{ id: string }>()
const busy = ref(false),
  feedback = ref(''),
  unavailable = ref(false)
const { session, data, loading, error, status, capture, current, reload } = usePageRead(
  () => discoveryApi.favoriteState(props.id),
  { private: true, key: () => props.id },
)
watch([() => session.user?.id, () => session.authGeneration, () => props.id], () => {
  busy.value = false
  feedback.value = ''
  unavailable.value = false
})
async function toggle() {
  if (!data.value || busy.value || unavailable.value) return
  const snapshot = capture(),
    desired = !data.value.favorited
  busy.value = true
  feedback.value = ''
  try {
    const result = await discoveryApi.setFavorite(props.id, desired)
    if (current(snapshot)) data.value = result
  } catch (cause) {
    if (current(snapshot)) {
      feedback.value = errorMessage(cause)
      if (cause instanceof ApiError && cause.status === 404) {
        data.value = null
        unavailable.value = true
      }
    }
  } finally {
    if (current(snapshot)) busy.value = false
  }
}
</script>
<template>
  <div class="favorite-control">
    <RouterLink
      v-if="!session.user"
      :to="{ path: '/login', query: loginQuery('/competitions/' + props.id) }"
      class="text-link"
      >登录后收藏</RouterLink
    >
    <template v-else>
      <span v-if="loading || !session.initialized || session.loading" role="status"
        >正在读取收藏状态…</span
      >
      <p v-else-if="unavailable || status === 404">
        赛事暂不可公开，无法更改收藏。已有收藏可在“我的收藏”中取消。
      </p>
      <div v-else-if="error">
        <FeedbackAlert :message="error" />
        <RouterLink
          v-if="status === 401"
          :to="{ path: '/login', query: loginQuery('/competitions/' + props.id) }"
          class="text-link"
          >重新登录</RouterLink
        >
        <ElButton v-else @click="reload">重试收藏状态</ElButton>
      </div>
      <ElButton
        v-else-if="data"
        :loading="busy"
        :disabled="busy"
        :aria-pressed="data.favorited"
        @click="toggle"
      >
        {{ data.favorited ? '取消收藏' : '收藏赛事' }}
      </ElButton>
      <FeedbackAlert :message="feedback" />
    </template>
  </div>
</template>
