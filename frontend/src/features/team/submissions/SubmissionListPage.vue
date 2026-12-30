<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { submissionApi, submissionLabel } from './api'
import { teamApi } from '../api'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { actionKeys, formatTime } from '../../competition/moderation/actionKeys'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import '../team.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const page = ref(1),
  acknowledged = ref(false),
  confirmed = ref(false),
  reason = ref(''),
  busy = ref(false),
  saved = ref(false),
  conflict = ref(false),
  feedback = ref(''),
  feedbackType = ref<'error' | 'success' | 'warning'>('success'),
  keys = actionKeys()
const { session, data, loading, error, status, capture, current, reload, retry } = usePageRead(
  async () => {
    const [team, submissions] = await Promise.all([
      teamApi.detail(id.value),
      submissionApi.list(id.value, page.value),
    ])
    return { team, submissions }
  },
  { private: true, key: () => `${id.value}:${page.value}` },
)
watch([() => session.user?.id, () => session.authGeneration, id], () => {
  page.value = 1
  resetInputs()
  busy.value = saved.value = conflict.value = false
  feedback.value = ''
  keys.clear()
})
function resetInputs() {
  acknowledged.value = confirmed.value = false
  reason.value = ''
}
watch(data, resetInputs)
const actionable = computed(
  () =>
    !!data.value &&
    data.value.team.lifecycle === 'ACTIVE' &&
    data.value.team.memberCount >= 1 &&
    data.value.team.memberCount <= data.value.team.capacity &&
    Number.isSafeInteger(data.value.team.version) &&
    data.value.team.version > 0,
)
const pending = computed(() =>
  data.value?.submissions.items.find((item) => item.state === 'PENDING'),
)
const blocked = computed(() => busy.value || saved.value || conflict.value || loading.value)
async function readCurrent() {
  if (busy.value) return
  const snapshot = capture()
  await reload()
  if (current(snapshot) && !error.value) {
    saved.value = conflict.value = false
    feedback.value = ''
  }
}
async function write(kind: 'submit' | 'withdraw') {
  if (!data.value || !session.user || !actionable.value || blocked.value) return
  const team = data.value.team,
    target = pending.value?.id
  if (kind === 'submit' && (team.reviewStatus !== 'DRAFT' || !acknowledged.value)) return
  if (
    kind === 'withdraw' &&
    (!target ||
      team.reviewStatus !== 'PENDING' ||
      !confirmed.value ||
      !reason.value.trim() ||
      reason.value.trim().length > 800)
  )
    return
  const snapshot = capture()
  busy.value = true
  feedback.value = ''
  try {
    if (kind === 'submit') {
      const body = { expectedVersion: team.version, eligibilityAcknowledged: true }
      await submissionApi.submit(
        id.value,
        body,
        keys.forRequest('recruitment-submit', id.value, body),
      )
    } else {
      const body = { expectedVersion: team.version, reason: reason.value.trim() }
      await submissionApi.withdraw(
        id.value,
        target!,
        body,
        keys.forRequest('recruitment-withdraw', `${id.value}:${target}`, body),
      )
    }
    if (!current(snapshot)) return
    saved.value = true
    await reload()
    if (current(snapshot)) {
      feedback.value = error.value
        ? '操作已保存，但最新记录未读取，请重新读取，不要重复提交。'
        : kind === 'submit'
          ? '招募已提交待处理，仍未公开。'
          : '招募已撤回，历史快照保留。'
      feedbackType.value = error.value ? 'warning' : 'success'
      if (!error.value) saved.value = false
    }
  } catch (cause) {
    if (current(snapshot)) {
      feedback.value = errorMessage(cause)
      feedbackType.value = 'error'
      conflict.value = cause instanceof ApiError && cause.status === 409
    }
  } finally {
    if (current(snapshot)) busy.value = false
  }
}
function changePage(next: number) {
  if (blocked.value) return
  resetInputs()
  feedback.value = ''
  page.value = next
}
</script>
<template>
  <div class="page-container account-page moderation-page submission-page">
    <div class="breadcrumb">
      <RouterLink :to="`/account/teams/${id}`">团队详情</RouterLink><span>/</span
      ><span>招募提交记录</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>招募提交记录</h1>
        <p>仅队长本人可查看。提交不代表审核通过，也不代表官方报名成功。</p>
      </div>
      <ElButton :disabled="busy || loading" @click="readCurrent">重新读取提交记录</ElButton>
    </div>
    <FeedbackAlert :message="feedback" :type="feedbackType" />
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.user ? readCurrent() : retry()"
    >
      <template v-if="data">
        <section class="form-card team-content">
          <h2>{{ data.team.name }}</h2>
          <p>
            团队版本 {{ data.team.version }} ·
            {{ data.team.lifecycle === 'ACTIVE' ? '有效团队' : '团队已终止' }} ·
            公开展示以实时条件为准
          </p>
          <RouterLink :to="`/account/teams/${id}/recruitment`" class="text-link"
            >查看与编辑私有招募草稿</RouterLink
          >
          <p v-if="conflict" role="status">状态已变化，请重新读取提交记录后重新确认。</p>
          <form
            v-if="actionable && data.team.reviewStatus === 'DRAFT'"
            class="team-form"
            @submit.prevent="write('submit')"
          >
            <fieldset :disabled="blocked">
              <legend>提交已保存的招募草稿</legend>
              <p>
                先核对草稿页中已保存的岗位与技能要求。提交会保存独立快照并冻结工作稿；若存在原已审公开招募，提交复审将暂停公开和新入队，撤回或驳回不恢复旧版，新的审核通过后才恢复。已关闭招募不会自动重开。
              </p>
              <p v-if="data.team.memberCount > 1">
                当前已有多位成员。核对或编辑时须保留有效成员及其岗位，人数和目标不能低于实际占用；来源迁移或队长转让后仍须独立复审，通过前不恢复公开。
              </p>
              <p>
                工作稿停用的岗位将在本次新审核通过后正式退役，原编码不能再用；撤回或驳回仍可恢复。若旧招募已向停用岗位招入成员，请先回草稿恢复原岗再提交。
              </p>
              <label class="team-confirm"
                ><input
                  v-model="acknowledged"
                  type="checkbox"
                />我已核对已保存草稿及参赛资格，确认提交待处理</label
              ><ElButton
                type="primary"
                native-type="submit"
                :loading="busy"
                :disabled="blocked || !acknowledged"
                >提交招募待处理</ElButton
              >
            </fieldset>
          </form>
          <form
            v-else-if="actionable && data.team.reviewStatus === 'PENDING' && pending"
            class="team-form"
            @submit.prevent="write('withdraw')"
          >
            <fieldset :disabled="blocked">
              <legend>撤回待处理招募 #{{ pending.id }}</legend>
              <p>当前草稿已冻结。撤回保留本次快照，不会自动提交后续修改。</p>
              <label for="withdraw-reason">撤回原因（最多800字符）</label
              ><textarea
                id="withdraw-reason"
                v-model="reason"
                rows="3"
                maxlength="800"
                required
              /><label class="team-confirm"
                ><input v-model="confirmed" type="checkbox" />确认撤回本次待处理招募</label
              ><ElButton
                native-type="submit"
                :loading="busy"
                :disabled="blocked || !confirmed || !reason.trim()"
                >撤回招募</ElButton
              >
            </fieldset>
          </form>
          <p v-else-if="data.team.reviewStatus === 'PENDING'" role="status">
            存在待处理招募，草稿已冻结。请到第一页查看；若第一页仍无记录，请重新读取。
          </p>
          <p v-else role="status">当前团队不支持提交或撤回；历史记录可继续查看。</p>
        </section>
        <section class="form-card team-content">
          <h2>历史提交 · 共 {{ data.submissions.total }} 条</h2>
          <p v-if="!data.submissions.items.length">
            尚无本页记录。先保存完整草稿，再明确确认提交。
          </p>
          <ul v-else class="submission-history">
            <li v-for="item in data.submissions.items" :key="item.id">
              <RouterLink :to="`/account/teams/${id}/submissions/${item.id}`" class="text-link"
                >查看提交 #{{ item.id }} 的历史快照</RouterLink
              >
              <p>
                {{ submissionLabel(item.state) }} · 提交时团队版本 {{ item.submittedVersion }} ·
                {{ formatTime(item.createdAt) }}
              </p>
              <p v-if="item.closedAt">关闭于 {{ formatTime(item.closedAt) }}</p>
            </li>
          </ul>
          <nav class="submission-pagination" aria-label="招募提交记录分页">
            <ElButton :disabled="blocked || page <= 1" @click="changePage(page - 1)"
              >上一页</ElButton
            ><span>第 {{ page }} 页</span
            ><ElButton
              :disabled="blocked || page * data.submissions.size >= data.submissions.total"
              @click="changePage(page + 1)"
              >下一页</ElButton
            >
          </nav>
        </section>
      </template>
    </ReadState>
  </div>
</template>
