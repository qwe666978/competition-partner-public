<script setup lang="ts">
import { computed } from 'vue'
import { isSnapshot, modes } from './model'
const props = defineProps<{ requirement: unknown }>()
const rule = computed(() => (isSnapshot(props.requirement) ? props.requirement : null))
</script>
<template>
  <section aria-label="岗位体育水平（送审时）">
    <h5>体育水平（送审时）</h5>
    <p v-if="!rule" role="alert">水平快照无法完整核对，请重新读取，不能当作未填写。</p>
    <template v-else>
      <p>
        {{ modes[rule.mode] }}<template v-if="rule.sport"> · {{ rule.sport.name }}</template>
      </p>
      <template v-if="rule.selection">
        <p>量表：{{ rule.selection.scaleName }}（{{ rule.selection.scaleCode }}）</p>
        <p>
          区间：{{ rule.selection.minimum.name }} 至 {{ rule.selection.maximum.name }}（含两端）
        </p>
        <p>
          目标：{{ rule.selection.target?.name ?? '未设置' }} ·
          {{ rule.hardRequired ? '声明为匹配必需' : '偏好要求' }}
        </p>
      </template>
      <p>
        冻结定义不自动换绑新版；提交时启用不代表当前启用，不证明个人能力或官方资格，也不改变申请或入队。
      </p>
    </template>
  </section>
</template>
