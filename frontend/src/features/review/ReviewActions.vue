<script setup lang="ts">
import { watch } from 'vue'
import { RouterLink } from 'vue-router'
import { ElButton } from 'element-plus'
import { useSessionStore } from '../../stores/session'
import { formatTime } from '../competition/moderation/actionKeys'
import ReadState from '../competition/moderation/ReadState.vue'
import { usePublicResumeEditor } from '../resume/usePublicResumeEditor'
import ReviewWriteControls from '../resume/ReviewWriteControls.vue'
import { eligibilityApi } from './eligibility-api'
import type { PartnerPair } from './partners-api'
import { windowApi } from './window-api'

const props = defineProps<{ pair: PartnerPair }>()
const emit = defineEmits<{ busy: [value: boolean] }>()
// The parent keys each editor by team and partner. A confirmation never follows a selection.
const { teamId: team, userId: target } = props.pair
const mine = `/account/teams/${team}/reviews/${target}`
const received = `/account/teams/${team}/received-reviews/${target}`
const identity = useSessionStore()
const { data, loading, error, status, command, requestRead, reread, discard, current, capture } =
  usePublicResumeEditor(
    async () => {
      const actor = identity.user?.id,
        generation = identity.authGeneration
      const view = await eligibilityApi.read(team, target)
      const check =
        view.state === 'PREPARATION_REQUIRED' &&
        actor === identity.user?.id &&
        generation === identity.authGeneration
          ? await windowApi.checkPreparation(team, target)
          : null
      return { ...view, check }
    },
    () => team + ':' + target,
    () => false,
  )
const hints = {
  READY_TO_PREPARE:
    '合作记录符合准备条件。确认后将按此刻团队绑定的已审赛事来源固定窗口，后续改版或重新入队不会重置时间。',
  INSUFFICIENT_OVERLAP: '共同在队时间尚未累计满 168 小时，暂不能评价。',
  COOPERATION_NOT_ENDED: '合作尚未有效结束，暂不能评价。',
  SOURCE_UNAVAILABLE: '团队绑定的赛事来源暂不符合审核要求，暂不能准备窗口。',
  ALREADY_PREPARED: '窗口已在其他页面准备，请重新核对资格。',
}
const labels = {
  PREPARATION_REQUIRED: '尚未准备评价窗口',
  ALREADY_REVIEWED: '已提交评价',
  COOLING_OFF: '仍在冷静期',
  ELIGIBLE: '已满足评价条件',
  WINDOW_EXPIRED: '评价时间已截止',
}
watch(
  () => command.state.busy || command.state.uncertain,
  (value) => emit('busy', value),
)
async function prepare() {
  if (data.value?.check?.state !== 'READY_TO_PREPARE' || loading.value || discard.value) return
  const snapshot = capture()
  await command.run(async (key) => {
    await windowApi.prepare(team, target, key)
    return '已准备评价窗口。'
  })
  if (current(snapshot) && command.state.done) await reread()
}
</script>
<template>
  <article class="form-card review-actions">
    <header>
      <h2>团队 #{{ team }} · 合作对象 #{{ target }}</h2>
      <ElButton :disabled="loading || command.state.busy" @click="requestRead"
        >重新核对资格</ElButton
      >
    </header>
    <div v-if="discard" role="alert">
      <p>重新读取将放弃本次确认和原操作键，服务器已保存的窗口仍然有效。</p>
      <ElButton @click="reread">放弃并重新读取</ElButton
      ><ElButton @click="discard = false">保留本次操作</ElButton>
    </div>
    <ReadState :loading="loading" :error="error" :status="status" @retry="requestRead">
      <section v-if="data">
        <h3 aria-live="polite">{{ labels[data.state] }}</h3>
        <p v-if="data.check">{{ hints[data.check.state] }}</p>
        <p v-if="data.check">
          共同在队累计满 168 小时后，从有效合作结束的第 48 小时起可评价，到第 30 天截止。
        </p>
        <ReviewWriteControls
          v-if="data.check?.state === 'READY_TO_PREPARE'"
          :command="command"
          :disabled="discard || loading"
          label="确认准备合作窗口"
          confirmation="我已核对团队与合作对象，同意固定评价窗口"
          @confirm="command.state.confirmed = $event"
          @perform="prepare"
        />
        <p v-if="data.opensAt && data.closesAt">
          开放于 {{ formatTime(data.opensAt) }}，截止于
          {{ formatTime(data.closesAt) }}（不含截止时刻）。
        </p>
        <p v-if="data.state === 'ELIGIBLE' && !data.submissionAvailable">
          当前尚未开放提交，请稍后再核对。
        </p>
        <p v-if="data.state === 'ALREADY_REVIEWED'">
          每队每人只能对同一伙伴评价一次。对方只能在你单独授权且达到展示时间后看到五维分数。
        </p>
        <nav v-if="data.state === 'ALREADY_REVIEWED' || data.submissionAvailable">
          <RouterLink :to="mine" class="button-link primary small">{{
            data.submissionAvailable ? '填写私有评价' : '查看我的评价'
          }}</RouterLink>
          <RouterLink
            v-if="data.state === 'ALREADY_REVIEWED'"
            :to="mine + '/score-sharing'"
            class="text-link"
            >管理五维展示</RouterLink
          >
          <RouterLink
            v-if="data.state === 'ALREADY_REVIEWED'"
            :to="mine + '/appeal-decision'"
            class="text-link"
            >查看处理结果</RouterLink
          >
        </nav>
      </section>
      <ReviewWriteControls
        v-else-if="command.state.done"
        :command="command"
        label="确认准备合作窗口"
        confirmation=""
      />
    </ReadState>
    <section>
      <h3>收到的评价与申诉</h3>
      <p>
        仅双方都提交或窗口截止后，才可能看到对方授权的五维。首次成功读取五维后开始计算 14
        天申诉期。单独查询申诉不会触发读取。
      </p>
      <nav>
        <RouterLink :to="received" class="text-link">查看收到的五维评价 →</RouterLink>
        <RouterLink :to="received + '/appeal'" class="text-link">申诉与进度 →</RouterLink>
      </nav>
    </section>
  </article>
</template>
<style scoped>
.review-actions {
  min-width: 0;
  overflow-wrap: anywhere;
}
.review-actions header,
.review-actions nav {
  display: flex;
  align-items: center;
  gap: 14px 24px;
  flex-wrap: wrap;
}
.review-actions header {
  justify-content: space-between;
}
.review-actions h2 {
  font-size: 1.25rem;
  margin: 0;
}
.review-actions h3 {
  font-size: 1.05rem;
  margin: 0;
}
.review-actions section {
  border-top: 1px solid var(--line);
  margin-top: 24px;
  padding-top: 24px;
}
.review-actions p {
  color: #52617a;
  line-height: 1.8;
  margin: 12px 0 16px;
}
</style>
