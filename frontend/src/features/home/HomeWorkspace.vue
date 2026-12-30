<script setup lang="ts">
import { computed, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { useUnreadStore } from '../../stores/unread'
import { usePageRead } from '../competition/moderation/usePageRead'
import { esportsEnabled } from '../release/features'
import { labels, readRecommendations } from '../matching/recommendations/api'
import { setupLink } from '../matching/setup/links'
import { readSummary } from './overview'

const unread = useUnreadStore()
const { data, session, error, loading, reload } = usePageRead(readSummary, { private: true })
const category = ref('')
const selected = computed(() =>
  category.value === 'ESPORTS' && !esportsEnabled.value ? '' : category.value,
)
const asked = ref(false)
const query = computed<Record<string, string>>(() => {
  const value: Record<string, string> = {}
  if (selected.value) value.categoryCode = selected.value
  return value
})
// Matching may be expensive. The user chooses whether and when to request it.
// Keep just the first public job and the broad empty-state reason in the page.
const peek = usePageRead(
  async () => {
    if (!asked.value) return null
    const page = await readRecommendations(undefined, undefined, query.value)
    const first = page.items[0]
    return { first: first?.userId === null ? first : null, empty: page.emptyReason }
  },
  { private: true, key: () => selected.value },
)
function check() {
  asked.value = true
  void peek.reload()
}
function choose(event: Event) {
  if (!(event.target instanceof globalThis.HTMLSelectElement)) return
  asked.value = false
  category.value = event.target.value
}
</script>
<template>
  <section v-if="session.user" class="workspace-strip" aria-label="我的组队进展">
    <div class="pending">
      <h2>我的组队进展</h2>
      <nav aria-label="我的团队与消息">
        <template v-if="data && !loading && !error">
          <RouterLink to="/account/teams"
            >管理的团队 <strong>{{ data.managedTeams }}</strong></RouterLink
          >
          <RouterLink to="/account/team-applications?status=PENDING"
            >待处理申请 <strong>{{ data.pendingApplications }}</strong></RouterLink
          >
          <RouterLink to="/account/team-invitations?status=PENDING&direction=RECEIVED"
            >待处理邀请 <strong>{{ data.receivedPendingInvitations }}</strong></RouterLink
          >
        </template>
        <span v-else-if="loading" role="status">正在读取组队进展…</span>
        <span v-else role="status"
          >组队进展暂不可用 <button type="button" @click="reload">重试</button></span
        >
        <RouterLink to="/notifications"
          >未读消息 <strong>{{ unread.count ?? '—' }}</strong></RouterLink
        >
      </nav>
      <p v-if="data && (data.pendingApplications || data.receivedPendingInvitations)">
        待处理含过期未结案的申请和收到的邀请。
      </p>
    </div>
    <div class="peek">
      <div class="peek-controls">
        <h2>岗位推荐</h2>
        <select aria-label="首页推荐领域" :value="selected" @change="choose">
          <option value="">知识与创作</option>
          <option value="SPORTS">体育</option>
          <option v-if="esportsEnabled" value="ESPORTS">电竞</option>
        </select>
        <button type="button" :disabled="peek.loading.value" @click="check">
          {{ asked ? '重新查看' : '查看推荐' }}
        </button>
      </div>
      <div aria-live="polite" class="peek-line">
        <template v-if="asked && peek.loading.value">正在读取岗位…</template>
        <template v-else-if="asked && peek.error.value"
          >暂时无法读取推荐。<RouterLink :to="{ path: '/account/recommendations', query }"
            >查看详情</RouterLink
          ></template
        >
        <template v-else-if="asked && peek.data.value">
          <template v-if="peek.data.value.first">
            <RouterLink class="first-job" :to="'/teams/' + peek.data.value.first.teamId"
              >{{ peek.data.value.first.teamName }} ·
              {{ peek.data.value.first.positionTitle }}</RouterLink
            >
            <span>{{ labels[peek.data.value.first.status] }}</span>
          </template>
          <span v-else>{{
            peek.data.value.empty === 'NO_PUBLIC_POSITIONS'
              ? '这个范围暂时没有公开岗位'
              : '本次没有可推荐的岗位'
          }}</span>
          <RouterLink :to="{ path: '/account/recommendations', query }">查看原因与筛选</RouterLink>
        </template>
        <template v-else>
          <span>只使用你已授权的资料。</span>
          <RouterLink :to="setupLink(selected)">检查匹配资料</RouterLink>
        </template>
      </div>
    </div>
  </section>
</template>

<style scoped>
.workspace-strip {
  display: grid;
  grid-template-columns: minmax(0, 1.15fr) minmax(0, 1fr);
  gap: 32px;
  border-top: 1px solid var(--line);
  padding: 22px 0;
  font-size: 14px;
}
h2 {
  font-size: 19px;
  line-height: 34px;
}
nav,
.peek-controls,
.peek-line {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
nav {
  gap: 10px 22px;
  margin-top: 10px;
}
nav strong {
  font-size: 17px;
  margin-left: 3px;
  color: var(--brand);
  font-variant-numeric: tabular-nums;
}
p,
.peek-line {
  color: var(--description);
  margin-top: 10px;
  line-height: 1.7;
}
p {
  font-size: 13px;
}
a:hover,
button:hover {
  text-decoration: underline;
  text-underline-offset: 4px;
}
.peek-controls h2 {
  margin-right: auto;
}
button,
select {
  border: 1px solid #c3cfe3;
  border-radius: 7px;
  font: inherit;
  background: white;
  padding: 6px 12px;
  height: 34px;
  cursor: pointer;
  color: var(--ink);
}
button,
.peek-line a {
  color: var(--brand);
}
button:disabled {
  opacity: 0.6;
  cursor: progress;
}
.first-job {
  overflow-wrap: anywhere;
}
</style>
