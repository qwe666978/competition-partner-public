<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { appealDecisionApi, outcomeLabels } from './appeal-decision-api'
import { usePageRead } from '../competition/moderation/usePageRead'
import ReadState from '../competition/moderation/ReadState.vue'
import { formatTime } from '../competition/moderation/actionKeys'
import '../resume/resume.css'
const props = defineProps<{ asAuthor?: boolean }>(),
  route = useRoute(),
  team = computed(() => String(route.params.id ?? '')),
  other = computed(() => String(route.params.target ?? ''))
const read = usePageRead(
  () =>
    props.asAuthor
      ? appealDecisionApi.authored(team.value, other.value)
      : appealDecisionApi.received(team.value, other.value),
  { private: true, key: () => `${team.value}:${other.value}:${props.asAuthor}` },
)
const { data, session, loading, error, status } = read
async function reload() {
  data.value = null
  await read.reload()
}
</script>
<template>
  <div class="page-container account-page resume-page">
    <h1>{{ asAuthor ? '本人所写评价的申诉结果' : '本人申诉的处理结果' }}</h1>
    <p>团队 #{{ team }} · 合作对象 #{{ other }}</p>
    <p>
      只查询本方向的最新结案结果、双方说明和时间。独立复核结案后显示复核结果。不会读取五维或重置首次展示时间；没有可访问结果时，不推断是否存在待处理申诉。
    </p>
    <ElButton :disabled="loading" @click="reload">重新读取处理结果</ElButton>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.user ? reload() : read.retry()"
    >
      <section v-if="data" class="form-card resume-content">
        <h2>已结案：{{ outcomeLabels[data.outcome] }}</h2>
        <p>处理时间：{{ formatTime(data.decidedAt) }}</p>
        <h2>双方可见的处理说明</h2>
        <p class="decision-note">{{ data.explanation }}</p>
        <p v-if="data.outcome === 'KEEP_RULES'">
          原展示授权、时机和账号条件仍适用，本结果不强制展示。
        </p>
        <p v-else>
          该方向五维对被评价者停止展示，作者重新授权不能恢复。作者本人原评分及私有历史保留。
        </p>
        <p>
          不代表认定造假；原申诉理由、审核员身份与其他私有内容不在结果内。申诉人可从本人申诉页单独授权复核，由另一位独立审核员决定是否维持或调整展示规则。
        </p>
      </section>
    </ReadState>
    <nav class="resume-link-nav">
      <RouterLink
        :to="
          asAuthor
            ? `/account/teams/${team}/reviews/${other}`
            : `/account/teams/${team}/received-reviews/${other}/appeal`
        "
        class="text-link"
        >{{ asAuthor ? '返回本人评价' : '返回本人申诉' }}</RouterLink
      >
    </nav>
  </div>
</template>
<style scoped>
.decision-note {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
</style>
