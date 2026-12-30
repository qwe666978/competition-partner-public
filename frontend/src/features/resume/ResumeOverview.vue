<script setup lang="ts">
import { RouterLink } from 'vue-router'
import type { ResumeOverview } from './overview'
import { domains } from './model'

defineProps<{ overview: ResumeOverview; total: number }>()
</script>

<template>
  <aside class="overview form-card" aria-label="个人履历概览">
    <h2>履历概览</h2>
    <dl class="metrics">
      <div>
        <dt>经历</dt>
        <dd>{{ total }}</dd>
      </div>
      <div>
        <dt>奖项</dt>
        <dd>{{ overview.awards }}</dd>
      </div>
      <div>
        <dt>已公开</dt>
        <dd>{{ overview.published.amount }}</dd>
      </div>
    </dl>
    <RouterLink
      v-if="overview.published.publicId"
      :to="`/resumes/${overview.published.publicId}`"
      class="text-link"
      >查看公开页与打印预览 →</RouterLink
    >
    <RouterLink v-else to="/account/resume-publication" class="text-link"
      >管理公开履历总开关 →</RouterLink
    >
    <h3>参赛领域</h3>
    <div v-for="d in overview.domains" :key="d.categoryCode" class="domain-row">
      <span>{{ domains[d.categoryCode] }}</span>
      <span class="track" aria-hidden="true"
        ><span :style="{ width: (100 * d.amount) / total + '%' }"></span
      ></span>
      <span>{{ d.amount }} 条</span>
    </div>
    <h3>最近记录的奖项</h3>
    <p v-if="!overview.awards">还没有记录奖项。打开一条经历，选择“奖项”即可添加。</p>
    <ol v-else>
      <li v-for="(a, i) in overview.recentAwards" :key="i">
        <RouterLink :to="`/account/experiences/${a.experienceId}/awards`">{{ a.name }}</RouterLink>
        <span v-if="a.levelText || a.awardedOn">{{
          [a.levelText, a.awardedOn].filter(Boolean).join(' · ')
        }}</span>
      </li>
    </ol>
    <p>只统计当前版本的自填记录，奖项以主办方认定为准。</p>
  </aside>
</template>

<style scoped>
.overview.form-card {
  padding: 26px;
  min-width: 0;
  align-self: start;
}
.overview h2 {
  font-size: 1.22rem;
  margin: 0;
}
.metrics {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 12px;
  margin: 24px 0 12px;
}
.metrics dt,
.overview p,
.overview li span {
  font-size: 0.875rem;
  color: #52617a;
}
.metrics dd {
  font-size: 1.875rem;
  font-weight: 650;
  margin: 4px 0 0;
  line-height: 1.25;
  font-variant-numeric: tabular-nums;
}
.overview h3 {
  font-size: 1rem;
  border-top: 1px solid var(--line);
  padding-top: 24px;
  margin: 24px 0 14px;
}
.domain-row {
  display: flex;
  align-items: center;
  gap: 12px;
  margin: 12px 0;
  font-size: 0.9rem;
}
.track {
  flex: 1;
  height: 7px;
  background: #edf1fc;
  border-radius: 3px;
  overflow: hidden;
}
.track span {
  display: block;
  height: 100%;
  background: #5068d9;
}
.overview p {
  line-height: 1.7;
  margin: 14px 0 0;
}
.overview ol {
  list-style: none;
  padding: 0;
  margin: 0;
}
.overview li {
  margin: 0 0 14px;
  overflow-wrap: anywhere;
}
.overview li a {
  font-weight: 600;
}
.overview li a:hover {
  color: var(--brand);
  text-decoration: underline;
}
.overview li span {
  display: block;
  margin-top: 4px;
}
</style>
