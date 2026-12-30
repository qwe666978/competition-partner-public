<script setup lang="ts">
defineProps<{ step: 1 | 2 | 3 | 4 | 5 | 6 }>()
const steps = ['选择比赛', '创建团队', '设置岗位', '匹配要求', '预览招募', '提交审核']
</script>
<template>
  <ol class="publication-steps" aria-label="发布招募">
    <li
      v-for="(label, index) in steps"
      :key="label"
      :aria-current="index + 1 === step ? 'step' : undefined"
    >
      <span aria-hidden="true">{{ index + 1 }}</span
      >{{ label }}
    </li>
  </ol>
</template>
<style scoped>
.publication-steps {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin: 0 0 24px;
  padding: 0;
  color: var(--muted);
  list-style: none;
  font-size: 14px;
}
li,
li span {
  display: flex;
  align-items: center;
}
li {
  gap: 8px;
  flex: 1;
  white-space: nowrap;
}
li:not(:last-child)::after {
  content: '';
  flex: 1;
  border-bottom: 1px solid var(--line);
  min-width: 10px;
}
li span {
  justify-content: center;
  border: 1px solid var(--line);
  color: var(--ink);
  width: 26px;
  height: 26px;
  border-radius: 50%;
  font-weight: 600;
}
li[aria-current] {
  color: var(--brand);
  font-weight: 700;
}
li[aria-current] span {
  background: var(--brand);
  border-color: var(--brand);
  color: white;
}
</style>
