<script setup lang="ts">
import { computed } from 'vue'
import { isPositionSportSnapshot, modes } from './model'
const props = defineProps<{ requirement: unknown }>()
const rule = computed(() => (isPositionSportSnapshot(props.requirement) ? props.requirement : null))
</script>
<template>
  <section aria-label="岗位运动位置（送审时）">
    <h5>运动位置（送审时）</h5>
    <p v-if="!rule" role="alert">运动位置快照无法完整核对，请重新读取，不能当作未填写。</p>
    <template v-else>
      <p>
        {{ modes[rule.mode] }}<template v-if="rule.sport"> · {{ rule.sport.name }}</template>
      </p>
      <ul v-if="rule.mode === 'SELECTED'">
        <li v-for="p in rule.positions" :key="p.id">{{ p.name }}</li>
      </ul>
      <p v-if="rule.mode === 'SELECTED'">
        满足任一位置即可 · {{ rule.hardRequired ? '声明为匹配必需' : '偏好要求' }}
      </p>
      <p>冻结声明不证明能力或资格；提交时启用不代表当前启用，本包不改变申请或入队。</p>
    </template>
  </section>
</template>
