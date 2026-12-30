<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { sharingApi } from './sharing-api'
import { dimensions, scoreLabels } from './private-api'
import { usePageRead } from '../competition/moderation/usePageRead'
import ReadState from '../competition/moderation/ReadState.vue'
import '../resume/resume.css'
const route = useRoute(),
  team = computed(() => String(route.params.id ?? '')),
  target = computed(() => String(route.params.target ?? ''))
const { data, session, loading, error, status, reload, retry } = usePageRead(
  () => sharingApi.received(team.value, target.value),
  { private: true, key: () => `${team.value}:${target.value}` },
)
</script>
<template>
  <div class="page-container account-page resume-page">
    <h1>收到的五维评价</h1>
    <p>团队 #{{ team }} · 合作对象 #{{ target }}</p>
    <p>这里只显示获授权且达到展示时机的五维。没有可访问结果时，不推断对方是否提交或授权。</p>
    <p>页面显示本次读取结果，不会自动更新；重新读取时会再次检查权限和授权。</p>
    <ElButton :disabled="loading" @click="reload">重新读取收到评价</ElButton>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.user ? reload() : retry()"
    >
      <section v-if="data" class="form-card resume-content">
        <h2>该对象给本人的五维</h2>
        <dl class="resume-details">
          <template v-for="k in dimensions" :key="k"
            ><dt>{{ scoreLabels[k] }}</dt>
            <dd>{{ data.scores[k] }} 分</dd></template
          >
        </dl>
        <p>{{ data.notice }}</p>
        <p>事实说明保持私有，不在这里展示。如需正式复核请走申诉流程。举报不受该期限限制。</p>
      </section>
    </ReadState>
    <nav class="resume-link-nav">
      <RouterLink
        :to="{
          path: '/account/reports',
          query: { kind: 'REVIEW', reference: target, teamId: team },
        }"
        class="text-link"
        >举报此评价</RouterLink
      >
      <RouterLink to="/account/reviews" class="text-link">返回合作评价</RouterLink>
      <RouterLink :to="`/account/teams/${team}/received-reviews/${target}/appeal`" class="text-link"
        >查看本人申诉日期与记录</RouterLink
      >
      <RouterLink :to="`/account/teams/${team}/cooperation-windows/${target}`" class="text-link"
        >返回合作窗口</RouterLink
      ><RouterLink :to="`/account/teams/${team}/reviews/${target}/eligibility`" class="text-link"
        >查看本人评分资格</RouterLink
      >
    </nav>
  </div>
</template>
