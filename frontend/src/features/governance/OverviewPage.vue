<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink } from 'vue-router'
import { usePageRead } from '../competition/moderation/usePageRead'
import ReadState from '../competition/moderation/ReadState.vue'
import { readData, displayTime } from '../../api/workspace'
import { useSessionStore } from '../../stores/session'
import { esportsEnabled } from '../release/features'
import '../../styles/workspace.css'
const session = useSessionStore()
const admin = computed(() => !!session.user?.roles.includes('ADMIN'))
const metrics = {
  activeUsers: '有效账号',
  competitions: '公开赛事',
  teams: '有效团队',
  publishedResumes: '已开启公开履历',
}
interface Counts extends Record<keyof typeof metrics, number> {
  openReports: number
  pendingAccounts: number
  pendingCompetitions: number
  pendingRechecks: number
}
const actions = { CLAIM: '领取', READ: '查看', DECIDE: '结案' }
interface Event {
  id: string
  actor: string
  action: keyof typeof actions
  recordedAt: string
}
const { data, loading, status, error, reviewer, retry } = usePageRead(
  async () => {
    if (!admin.value) return null
    const [stats, log] = await Promise.all([
      readData<Counts>('/admin/overview'),
      readData<Event[]>('/admin/overview/events'),
    ])
    return { stats, log }
  },
  { private: true, reviewer: true, key: () => admin.value },
)
const groups = computed(() => [
  {
    title: '赛事与招募',
    items: [
      ['赛事线索', 'competition-leads'],
      ['待审赛事', 'competition-submissions', data.value?.stats.pendingCompetitions],
      ['公开管理', 'competition-publication'],
      ['归档申诉', 'archive-appeals'],
      ['招募审核', 'team-recruitment-submissions'],
    ],
  },
  {
    title: '履历与评价',
    items: [
      ['材料审核', 'evidence-review-tasks'],
      ['评价申诉', 'review-appeal-tasks'],
      ['独立复核', 'review-rechecks', data.value?.stats.pendingRechecks],
    ],
  },
  {
    title: '举报与账号',
    items: [
      ['举报处理', 'reports', data.value?.stats.openReports],
      ...(admin.value ? [['账号申请', 'account-requests', data.value?.stats.pendingAccounts]] : []),
    ],
  },
  ...(admin.value
    ? [
        {
          title: '匹配词典',
          items: [
            ['运动与位置', 'matching-sports'],
            ['城市与场地', 'matching-sport-venues'],
            ...(esportsEnabled.value ? [['电竞游戏与赛季', 'matching-games']] : []),
          ],
        },
      ]
    : []),
])
</script>
<template>
  <main class="page-container workspace">
    <div class="row">
      <h1>审核工作台</h1>
      <button v-if="admin" @click="retry" :disabled="loading">刷新概览</button>
    </div>
    <p>请先核对是否与事项有关。仅领取任务的审核员可以查看授权范围内的内容。</p>
    <ReadState
      :login="!session.user"
      :loading="loading"
      :error="error"
      :status="status"
      :forbidden="!!session.user && !reviewer"
      @retry="retry"
    />
    <template v-if="reviewer">
      <dl v-if="admin && data && !error && !loading" class="metrics sheet">
        <div v-for="(label, key) in metrics" :key="key">
          <dt>{{ label }}</dt>
          <dd>{{ data.stats[key] }}</dd>
        </div>
      </dl>
      <section class="sheet">
        <h2>工作队列</h2>
        <p v-if="admin">数字为当前待处理总数，实际可领取范围由各项权限决定。</p>
        <div v-for="group in groups" class="row" :key="group.title">
          <h3>{{ group.title }}</h3>
          <div class="toolbar">
            <RouterLink
              v-for="[title, path, count] in group.items"
              :key="String(path)"
              :to="'/admin/' + path"
              >{{ title
              }}<span v-if="count !== undefined && !loading && !error"
                >（{{ count }}）</span
              ></RouterLink
            >
          </div>
        </div>
      </section>
      <section v-if="admin && data && !loading && !error" class="sheet">
        <h2>举报操作记录</h2>
        <p>最近 50 条审核操作。此处不显示举报人、说明或处理正文。</p>
        <p v-if="!data.log.length">暂无审核操作。</p>
        <table v-else>
          <thead>
            <tr>
              <th>时间</th>
              <th>处理人</th>
              <th>操作</th>
              <th>任务编号</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(e, i) in data.log" :key="i">
              <td>{{ displayTime(e.recordedAt) }}</td>
              <td>{{ e.actor }}</td>
              <td>{{ actions[e.action] }}</td>
              <td>{{ e.id }}</td>
            </tr>
          </tbody>
        </table>
      </section>
    </template>
  </main>
</template>
<style scoped>
.metrics {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 18px;
}
.metrics dt {
  font-size: 14px;
  color: var(--secondary);
}
.metrics dd {
  font-size: 26px;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
  margin: 2px 0;
}
.workspace .row h3 {
  flex: 0 0 114px;
  margin: 0;
}
.workspace .toolbar {
  margin: 3px 0;
}
table {
  width: 100%;
  border-collapse: collapse;
  text-align: left;
  font-size: 14px;
}
td,
th {
  border-bottom: 1px solid var(--line);
  padding: 10px 5px;
  overflow-wrap: anywhere;
}
</style>
