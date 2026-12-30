<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { ElButton } from 'element-plus'
import { appealAccessApi, type AppealTask, type TaskScope } from './appeal-access-api'
import { usePageRead } from '../competition/moderation/usePageRead'
import { useReviewWrite } from '../resume/useReviewWrite'
import ReviewWriteControls from '../resume/ReviewWriteControls.vue'
import ReadState from '../competition/moderation/ReadState.vue'
import { formatTime } from '../competition/moderation/actionKeys'
import '../resume/resume.css'
const scope = ref<TaskScope>('UNCLAIMED'),
  page = ref(1),
  chosen = ref<AppealTask | null>(null),
  discard = ref(false)
const read = usePageRead(() => appealAccessApi.queue(scope.value, page.value), {
  private: true,
  reviewer: true,
  key: () => `${scope.value}:${page.value}`,
})
const { session, data, loading, error, status, reviewer } = read
const command = useReviewWrite(
  () => `${scope.value}:${page.value}:${session.user?.id}:${session.authGeneration}`,
  (code, message) => {
    data.value = null
    chosen.value = null
    status.value = code
    error.value = message
  },
)
const locked = computed(
  () =>
    loading.value ||
    command.state.busy ||
    command.state.uncertain ||
    command.state.blocked ||
    command.state.done,
)
watch(
  [scope, page, () => session.user?.id, () => session.authGeneration],
  () => {
    chosen.value = null
    discard.value = false
    command.reset()
  },
  { flush: 'sync' },
)
watch(chosen, () => {
  command.state.confirmed = false
})
watch(
  scope,
  () => {
    page.value = 1
  },
  { flush: 'sync' },
)
async function reload() {
  if (command.state.busy || loading.value) return
  chosen.value = null
  discard.value = false
  command.reset()
  data.value = null
  await read.reload()
}
function requestRead() {
  if (chosen.value || command.state.uncertain || command.state.confirmed) discard.value = true
  else void reload()
}
function claim() {
  if (
    locked.value ||
    !chosen.value ||
    !command.state.confirmed ||
    !data.value?.items.some((t) => t.id === chosen.value?.id && t.state === 'UNCLAIMED')
  )
    return
  const id = chosen.value.id
  void command.run(async (key) => {
    await appealAccessApi.claim(id, key)
    return '领取回执已确认。回执不保证当前仍可访问，请主动打开任务核对授权。'
  })
}
</script>
<template>
  <div class="page-container account-page resume-page">
    <h1>评价申诉审核任务</h1>
    <RouterLink class="text-link" to="/admin/review-rechecks">处理已结案申诉的独立复核</RouterLink>
    <p>仅列获独立授权的最少任务信息；不能领取自己参与的评价，不转派或自动释放。</p>
    <ElButton :disabled="loading || command.state.busy" @click="requestRead">重新读取任务</ElButton>
    <section v-if="discard" class="form-card" role="alert">
      <p>重新读取会放弃选择和原请求恢复记录，不会撤销服务器可能已完成的领取。</p>
      <ElButton @click="reload">确认放弃并重新读取</ElButton
      ><ElButton @click="discard = false">保留本页状态</ElButton>
    </section>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      :forbidden="!!session.user && !reviewer"
      @retry="session.user ? requestRead() : read.retry()"
    >
      <section v-if="data" class="form-card resume-content">
        <label for="appeal-task-scope">任务范围</label
        ><select
          id="appeal-task-scope"
          v-model="scope"
          :disabled="command.state.busy || command.state.uncertain"
        >
          <option value="UNCLAIMED">待领取</option>
          <option value="MINE">我已领取</option>
        </select>
        <p v-if="!data.items.length">
          该范围暂无可访问任务，不据此推断申诉人的身份或其他任务状态。
        </p>
        <ol class="resume-history">
          <li v-for="t in data.items" :key="t.id">
            <h2>任务 {{ t.id }}</h2>
            <p>
              提交于 {{ formatTime(t.submittedAt) }} ·
              {{ t.state === 'CLAIMED' ? '已领取' : '待领取' }}
            </p>
            <label v-if="t.state === 'UNCLAIMED'" class="resume-confirm"
              ><input
                v-model="chosen"
                type="radio"
                :value="t"
                :disabled="locked"
              />选择领取此任务</label
            >
            <RouterLink v-else :to="`/admin/review-appeal-tasks/${t.id}`" class="text-link"
              >打开已领取任务</RouterLink
            >
          </li>
        </ol>
        <ReviewWriteControls
          v-if="scope === 'UNCLAIMED'"
          :command="command"
          :disabled="locked || !chosen"
          label="领取申诉审核任务"
          confirmation="我确认仅为本次申诉审阅必要内容，不转发或另作他用"
          @confirm="command.state.confirmed = $event"
          @perform="claim"
        />
        <RouterLink
          v-if="command.state.done && chosen"
          :to="`/admin/review-appeal-tasks/${chosen.id}`"
          class="text-link"
          >打开本次领取任务</RouterLink
        >
        <div class="resume-pagination">
          <ElButton
            :disabled="page <= 1 || loading || command.state.busy || command.state.uncertain"
            @click="page--"
            >上一页</ElButton
          ><span>第 {{ page }} 页</span
          ><ElButton
            :disabled="
              page >= 1000000 ||
              page * 20 >= data.total ||
              loading ||
              command.state.busy ||
              command.state.uncertain
            "
            @click="page++"
            >下一页</ElButton
          >
        </div>
      </section>
    </ReadState>
    <nav class="resume-link-nav">
      <RouterLink to="/admin/evidence-review-tasks" class="text-link">返回材料审核任务</RouterLink>
    </nav>
  </div>
</template>
<style scoped>
h2 {
  overflow-wrap: anywhere;
}
</style>
