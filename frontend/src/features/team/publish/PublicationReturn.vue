<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
const route = useRoute()
// 只从已知编辑器返回固定的团队向导，不接收来源地址。
const id = computed(() =>
  route.query.from === 'publish' &&
  /^\/account\/teams\/[1-9]\d*\/(?:matching|schedule|position-(?:time|location|experience|cooperation|sport(?:-level)?)|sport(?:-venues)?|game(?:-platform|-region|-jobs)?)(?:\/[^/]+)?$/.test(
    route.path,
  )
    ? String(route.params.id || '')
    : '',
)
</script>
<template>
  <nav v-if="id" class="page-container publish-return" aria-label="招募向导">
    <RouterLink class="text-link" :to="`/account/teams/${id}/publish`">← 返回招募向导</RouterLink>
    <span>修改后请先在本页保存，再返回核对。</span>
  </nav>
</template>
<style scoped>
.publish-return {
  display: flex;
  gap: 18px;
  align-items: baseline;
  font-size: 14px;
  margin-block: 20px 0;
  color: var(--muted);
}
</style>
