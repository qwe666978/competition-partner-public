<script setup lang="ts">
import { computed } from 'vue'
import { isRequirement, syncLabels } from './model'
const props = defineProps<{ requirement: unknown }>()
const value = computed(() => (isRequirement(props.requirement) ? props.requirement : null))
</script>
<template>
  <div class="position-time-snapshot">
    <h5>该次提交的岗位时间要求</h5>
    <p v-if="!value" role="alert">
      岗位时间要求未能完整读取，不能按未填写处理。请重新读取完整快照。
    </p>
    <template v-else>
      <p>
        同步状态：{{ syncLabels[value.syncMode] }}；每周共同小时：{{
          value.weeklyHours ?? '未填写 / 未知'
        }}
      </p>
      <p>匹配硬下限：{{ value.hardMinimum ? '已设置，仅用于后续匹配筛选' : '未设置' }}</p>
      <p v-if="value.syncMode === 'NOT_REQUIRED'">
        不要求同步不代表双方接受异步，也不代表时间满分。
      </p>
    </template>
  </div>
</template>
