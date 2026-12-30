<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { ApiError } from '../../api/http'
import { useSessionStore } from '../../stores/session'
import { windowApi } from './window-api'
import { usePublicResumeEditor } from '../resume/usePublicResumeEditor'
import ReviewWriteControls from '../resume/ReviewWriteControls.vue'
import ReadState from '../competition/moderation/ReadState.vue'
import { formatTime } from '../competition/moderation/actionKeys'
import '../resume/resume.css'
const route = useRoute(),
  team = computed(() => String(route.params.id ?? '')),
  target = computed(() => String(route.params.target ?? ''))
const identity = useSessionStore()
const editor = usePublicResumeEditor(
  async () => {
    const t = team.value,
      u = target.value,
      who = identity.user?.id,
      generation = identity.authGeneration
    const view = await windowApi.read(t, u)
    if (
      t !== team.value ||
      u !== target.value ||
      who !== identity.user?.id ||
      generation !== identity.authGeneration
    )
      throw new ApiError(0, { code: 'STALE_READ', message: '页面身份或对象已变化，请重新读取。' })
    const check = view.state === 'NOT_PREPARED' ? await windowApi.checkPreparation(t, u) : null
    return { ...view, check }
  },
  () => `${team.value}:${target.value}`,
  () => false,
)
const { data, session, loading, error, status, command, discard, requestRead, reread, retry } =
  editor
const disabled = computed(
  () =>
    !data.value ||
    data.value.state !== 'NOT_PREPARED' ||
    data.value.check?.state !== 'READY_TO_PREPARE' ||
    loading.value ||
    !!error.value ||
    command.state.busy ||
    command.state.done ||
    command.state.blocked ||
    command.state.uncertain,
)
const labels = {
  NOT_PREPARED: '尚未准备合作窗口',
  COOLING_OFF: '合作窗口仍在冷静期',
  WINDOW_OPEN: '合作日期窗口已开放',
  WINDOW_EXPIRED: '合作日期窗口已结束',
}
const checkLabels = {
  READY_TO_PREPARE:
    '当前符合窗口准备条件。确认准备时仍会重新校验；这不表示日期窗口已开放或能够评分。',
  INSUFFICIENT_OVERLAP: '共同合作时长尚未达到要求，暂不能准备窗口。',
  COOPERATION_NOT_ENDED: '合作尚未有效终止，暂不能准备窗口。',
  SOURCE_UNAVAILABLE: '团队绑定来源暂不满足已审条件，不能准备窗口。请核对后重新读取。',
  ALREADY_PREPARED: '该合作窗口已经准备，请重新读取查看已保存的日期。',
}
async function perform() {
  if (disabled.value || !command.state.confirmed) return
  const t = team.value,
    u = target.value
  await command.run(async (key) => {
    await windowApi.prepare(t, u, key)
    return '准备回执已确认。请重新读取当前窗口；回执不代表此刻仍在开放期，也不是评分许可。'
  })
}
</script>
<template>
  <div class="page-container account-page resume-page">
    <h1>合作窗口</h1>
    <p>团队 #{{ team }} · 合作对象 #{{ target }}</p>
    <p>
      这里只核对站内合作的日期窗口，窗口开放不代表已获得评分资格。请通过下方“查看本人评分资格”核对提交权限。
    </p>
    <ElButton :disabled="loading || command.state.busy" @click="requestRead"
      >重新读取合作窗口</ElButton
    >
    <section v-if="discard" class="form-card" role="alert">
      <p>重新读取会放弃本页确认和原请求恢复记录，不会撤销服务器可能已保存的窗口。</p>
      <ElButton @click="reread">确认放弃并重新读取</ElButton
      ><ElButton @click="discard = false">保留本页状态</ElButton>
    </section>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.user ? requestRead() : retry()"
    >
      <section v-if="data || command.state.done" class="form-card resume-content">
        <template v-if="data && !command.state.done">
          <h2 aria-live="polite">{{ labels[data.state] }}</h2>
          <template v-if="data.state === 'NOT_PREPARED'">
            <p v-if="data.check" aria-live="polite">{{ checkLabels[data.check.state] }}</p>
            <p>查询不会自动准备。服务器会核对双方累计至少168小时的共同成员历史及有效终止时间。</p>
            <p>
              首次准备采用团队当时绑定的已审赛事来源；保存前来源可能更新。保存后不随赛事改版、来源迁移或重新入队自动改变。
            </p>
            <form @submit.prevent="perform">
              <ReviewWriteControls
                :command="command"
                :disabled="disabled"
                label="确认准备合作窗口"
                confirmation="我已核对团队与合作对象，确认按首次准备时的绑定来源固定窗口"
                @confirm="command.state.confirmed = $event"
                @perform="perform"
              />
            </form>
          </template>
          <template v-else>
            <dl class="resume-details">
              <dt>合作终止锚点</dt>
              <dd>{{ formatTime(data.terminationAt!) }}</dd>
              <dt>窗口开放时间（含）</dt>
              <dd>{{ formatTime(data.opensAt!) }}</dd>
              <dt>窗口截止时间（不含）</dt>
              <dd>{{ formatTime(data.closesAt!) }}</dd>
            </dl>
            <p>
              终止后48小时起开放，终止后30天截止。已保存日期不因重新入队重置，公开履历与拉黑设置不改变此窗口。
            </p>
            <p>这是本次读取的状态；页面不会自动更新，请重新读取核对。</p>
          </template>
        </template>
        <ReviewWriteControls v-else :command="command" label="确认准备合作窗口" confirmation="" />
      </section>
    </ReadState>
    <p>主动查看并首次成功读取对方五维后，14 天申诉期开始计算。</p>
    <nav class="resume-link-nav">
      <RouterLink to="/account/reviews" class="text-link">返回合作评价</RouterLink>
      <RouterLink :to="`/account/teams/${team}/received-reviews/${target}`" class="text-link"
        >查看该对象给本人的五维</RouterLink
      >
      <RouterLink :to="`/account/teams/${team}/reviews/${target}/eligibility`" class="text-link"
        >查看本人评分资格</RouterLink
      >
      <RouterLink :to="`/account/teams/${team}/cooperation-partners`" class="text-link"
        >返回合作对象</RouterLink
      >
      <RouterLink to="/account/team-memberships" class="text-link">返回我的成员关系</RouterLink>
    </nav>
  </div>
</template>
