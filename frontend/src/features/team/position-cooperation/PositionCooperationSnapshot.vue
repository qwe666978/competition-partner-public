<script setup lang="ts">
import { computed } from 'vue'
import { isCooperationMode, cooperationLabels, cooperationHelp } from './model'
const props = defineProps<{ requirement: unknown }>()
const value = computed(() => (isCooperationMode(props.requirement) ? props.requirement : null))
</script>
<template>
  <div class="position-cooperation-snapshot">
    <h5>该次提交的岗位合作方式</h5>
    <p v-if="!value" role="alert">
      岗位合作方式未能完整读取，不能按未填写处理。请重新读取完整快照。
    </p>
    <template v-else>
      <p>合作方式要求：{{ cooperationLabels[value] }}</p>
      <p>{{ cooperationHelp[value] }}</p>
    </template>
  </div>
</template>
