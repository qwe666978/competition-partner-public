<script setup lang="ts">
import { type ReviewSummary, dimensions } from './summary'
defineProps<{ summary: ReviewSummary }>()
</script>
<template>
  <section class="review-summary">
    <h3>合作评价</h3>
    <p v-if="summary.state === 'INSUFFICIENT'">已授权的评价样本不足，暂不显示均分。</p>
    <template v-else
      ><p>
        来自 {{ summary.reviewers }} 名队友、{{ summary.teams }} 支团队的
        {{ summary.samples }} 份评价。每份等权，每项满分 5 分。
      </p>
      <dl>
        <div v-for="m in summary.means" :key="m.dimension">
          <dt>{{ dimensions[m.dimension] }}</dt>
          <dd>{{ m.average.toFixed(2) }}</dd>
        </div>
      </dl>
      <p>只统计符合展示规则的站内合作评价。样本有限，不能代表参赛资格或官方成绩。</p></template
    >
  </section>
</template>
<style scoped>
.review-summary {
  border-block: 1px solid #d7e0ee;
  padding-block: 14px;
  break-inside: avoid;
}
.review-summary dl {
  display: flex;
  gap: 22px;
  justify-content: space-between;
  flex-wrap: wrap;
}
.review-summary dd {
  margin: 2px 0;
  font-weight: 650;
  font-size: 22px;
  font-variant-numeric: tabular-nums;
}
.review-summary dt {
  color: #4e617a;
}
</style>
