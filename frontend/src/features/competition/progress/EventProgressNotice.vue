<script setup lang="ts">
import { eventProgressLabels } from './labels'
defineProps<{ value?: string }>()
</script>
<template>
  <div class="event-progress-notice">
    <p>
      赛事进行状态：{{
        eventProgressLabels[value ?? 'UNREPORTED'] ?? eventProgressLabels.UNREPORTED
      }}
    </p>
    <p v-if="value === 'CANCELLED'" class="draft-hint">
      本版本记录赛事取消。原报名时间不能作为继续参赛或报名的依据，请核对官方公告。
    </p>
    <p v-else-if="value === 'ENDED'" class="draft-hint">赛事结束不代表站内用户已参赛或获奖。</p>
  </div>
</template>
