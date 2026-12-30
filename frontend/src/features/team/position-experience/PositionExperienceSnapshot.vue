<script setup lang="ts">
import { computed } from 'vue'
import { isExperienceRule } from './model'
const props = defineProps<{ requirement: unknown }>()
const rule = computed(() => (isExperienceRule(props.requirement) ? props.requirement : null))
</script>
<template>
  <div>
    <p v-if="!rule" role="alert">经验期望未能完整读取，不能按未填写或不限处理，请重新读取快照。</p>
    <template v-else
      ><p>
        经验期望（送审时）：{{
          rule.mode === 'UNKNOWN'
            ? '未填写'
            : rule.mode === 'UNLIMITED'
              ? '不限经验'
              : `同领域经历 ${rule.expectedCount} 次`
        }}
      </p>
      <p>经验期望用于推荐评分，不是申请或入队门槛，也不代表经历或奖项已经核验。</p></template
    >
  </div>
</template>
