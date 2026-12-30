<script setup lang="ts">
import { ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { reviewApi, type Task } from './review-api'
import { usePageRead } from '../competition/moderation/usePageRead'
import ReadState from '../competition/moderation/ReadState.vue'
import { useReviewWrite } from './useReviewWrite'
import ReviewWriteControls from './ReviewWriteControls.vue'
import './resume.css'
const route = useRoute(),
  scope = ref('UNCLAIMED'),
  page = ref(1),
  chosen = ref<Task | null>(null),
  result = ref('')
const read = usePageRead(() => reviewApi.queue(scope.value, page.value), {
    private: true,
    reviewer: true,
    key: () => `${scope.value}:${page.value}`,
  }),
  { session, data, loading, error, status, reviewer } = read
const command = useReviewWrite(
  () =>
    `${route.fullPath}:${scope.value}:${page.value}:${session.user?.id}:${session.authGeneration}`,
  (code, message) => {
    data.value = null
    chosen.value = null
    result.value = ''
    status.value = code
    error.value = message
  },
)
watch([scope, page, () => session.user?.id, () => session.authGeneration], () => {
  chosen.value = null
  result.value = ''
  command.reset()
})
watch(chosen, () => (command.state.confirmed = false))
async function reload() {
  chosen.value = null
  result.value = ''
  command.reset()
  await read.reload()
}
function claim() {
  if (!chosen.value) return
  const target = chosen.value.id,
    version = chosen.value.requestVersion,
    who = session.user?.id,
    auth = session.authGeneration
  void command.run(async (key) => {
    await reviewApi.claim(target, version, key)
    if (session.user?.id === who && session.authGeneration === auth) result.value = target
    return '已收到领取回执；请打开任务核对当前访问权限。'
  })
}
</script>
<template>
  <div class="page-container account-page resume-page">
    <nav class="resume-link-nav">
      <RouterLink to="/admin/review-appeal-tasks" class="text-link">评价申诉审核任务</RouterLink>
    </nav>
    <div class="page-title-row">
      <div>
        <h1>材料审核任务</h1>
        <p>领取前仅显示最少任务信息；不允许自审或转派。</p>
      </div>
      <ElButton :disabled="loading || command.state.busy || command.state.uncertain" @click="reload"
        >重新读取任务</ElButton
      >
    </div>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      :forbidden="!!session.user && !reviewer"
      @retry="read.retry"
      ><section v-if="data" class="form-card resume-content">
        <label for="review-scope">任务范围</label
        ><select
          id="review-scope"
          v-model="scope"
          :disabled="command.state.busy || command.state.uncertain"
        >
          <option value="UNCLAIMED">待领取</option>
          <option value="MINE">我已领取</option>
        </select>
        <p v-if="!data.items.length">该范围暂无任务。</p>
        <ol class="resume-history">
          <li v-for="(t, i) in data.items" :key="t.id" :data-request-id="t.id">
            <h2>
              任务 {{ (page - 1) * 20 + i + 1 }} · {{ t.targetKind === 'AWARD' ? '奖项' : '经历' }}
            </h2>
            <p>
              内容第 {{ t.contentVersion }} 版 · 申请状态版本 {{ t.requestVersion }} ·
              {{ new Date(t.consentedAt).toLocaleString('zh-CN') }}
            </p>
            <label v-if="!t.claimed" class="resume-confirm"
              ><input
                v-model="chosen"
                type="radio"
                :value="t"
                :disabled="
                  command.state.busy ||
                  command.state.uncertain ||
                  command.state.blocked ||
                  command.state.done
                "
              />选择领取此任务</label
            ><RouterLink v-else :to="`/admin/evidence-review-tasks/${t.id}`" class="text-link"
              >打开已领取任务</RouterLink
            >
          </li>
        </ol>
        <ReviewWriteControls
          v-if="scope === 'UNCLAIMED'"
          :command="command"
          @confirm="command.state.confirmed = $event"
          label="领取审核任务"
          confirmation="我确认仅为本次任务审阅必要内容和所选材料，不转发或另作他用"
          :disabled="!chosen"
          @perform="claim"
        /><RouterLink v-if="result" :to="`/admin/evidence-review-tasks/${result}`" class="text-link"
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
              page * 20 >= data.total || loading || command.state.busy || command.state.uncertain
            "
            @click="page++"
            >下一页</ElButton
          >
        </div>
      </section></ReadState
    >
  </div>
</template>
