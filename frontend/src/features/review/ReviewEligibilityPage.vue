<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { eligibilityApi } from './eligibility-api'
import { usePageRead } from '../competition/moderation/usePageRead'
import ReadState from '../competition/moderation/ReadState.vue'
import { formatTime } from '../competition/moderation/actionKeys'
import '../resume/resume.css'
const route = useRoute(),
  team = computed(() => String(route.params.id ?? '')),
  target = computed(() => String(route.params.target ?? ''))
const { session, data, loading, error, status, reload, retry } = usePageRead(
  () => eligibilityApi.read(team.value, target.value),
  { private: true, key: () => `${team.value}:${target.value}` },
)
const labels = {
  PREPARATION_REQUIRED: '需要先准备合作窗口',
  ALREADY_REVIEWED: '本人在本团队已评价该对象',
  COOLING_OFF: '仍在冷静期',
  ELIGIBLE: '本次查询满足P10规则',
  WINDOW_EXPIRED: '评分日期窗口已结束',
}
</script>
<template>
  <div class="page-container account-page resume-page">
    <h1>本人评分资格</h1>
    <p>团队 #{{ team }} · 合作对象 #{{ target }}</p>
    <p>这里只查看本人方向的规则状态，不展示对方评价或提交情况。</p>
    <ElButton :disabled="loading" @click="reload">重新读取评分资格</ElButton>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.user ? reload() : retry()"
    >
      <section v-if="data" class="form-card resume-content">
        <p v-if="!data.submissionAvailable && data.state !== 'ALREADY_REVIEWED'">
          当前不能提交评分，请核对下方规则状态。
        </p>
        <h2 aria-live="polite">{{ labels[data.state] }}</h2>
        <p v-if="data.state === 'PREPARATION_REQUIRED'">
          查询不会自动准备窗口。请先返回合作窗口，核对并明确确认准备。
        </p>
        <p v-else-if="data.state === 'ALREADY_REVIEWED'">
          本人在该团队的同一方向已有记录，重新入队不会增加评价次数。这里不读取或展示评分内容。
        </p>
        <p v-else-if="data.state === 'ELIGIBLE'">
          本次查询满足P10的账号、历史、固定日期及未重复条件。{{
            data.submissionAvailable
              ? '可进入私有评价页填写，提交时仍会重新检查资格。'
              : '评分提交尚未开放，请稍后重新读取。'
          }}
        </p>
        <p v-else-if="data.state === 'COOLING_OFF'">尚未到固定窗口的开放时间，请稍后重新读取。</p>
        <p v-else>固定窗口已截止，重新准备或重新入队不会重开。</p>
        <dl v-if="data.state !== 'PREPARATION_REQUIRED'" class="resume-details">
          <dt>合作终止锚点</dt>
          <dd>{{ formatTime(data.terminationAt!) }}</dd>
          <dt>开放时间（含）</dt>
          <dd>{{ formatTime(data.opensAt!) }}</dd>
          <dt>截止时间（不含）</dt>
          <dd>{{ formatTime(data.closesAt!) }}</dd>
        </dl>
        <p>
          这是服务器本次读取的状态，页面不会自动更新。后续提交仍须服务端重新校验，站内合作不证明官方报名或获奖。
        </p>
        <RouterLink
          v-if="data.submissionAvailable || data.state === 'ALREADY_REVIEWED'"
          :to="`/account/teams/${team}/reviews/${target}`"
          class="text-link"
          >{{ data.state === 'ALREADY_REVIEWED' ? '查看本人私有评价' : '填写私有评价' }}</RouterLink
        >
      </section>
    </ReadState>
    <nav class="resume-link-nav">
      <RouterLink :to="`/account/teams/${team}/cooperation-windows/${target}`" class="text-link"
        >返回合作窗口</RouterLink
      ><RouterLink :to="`/account/teams/${team}/cooperation-partners`" class="text-link"
        >返回合作对象</RouterLink
      >
    </nav>
  </div>
</template>
