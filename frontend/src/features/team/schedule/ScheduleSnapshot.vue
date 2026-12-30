<script setup lang="ts">
import { computed } from 'vue'
import { isSchedule, weekdays, minuteLabel } from './model'
import './schedule.css'
const props = defineProps<{ schedule: unknown }>()
const value = computed(() => (isSchedule(props.schedule) ? props.schedule : null))
</script>
<template>
  <section class="schedule-snapshot" aria-label="该次提交的团队时间">
    <h3>该次提交的团队时间</h3>
    <p>送审时冻结的期望窗口，不代表成员承诺或时间适配度。</p>
    <p v-if="!value" role="alert">团队时间未能完整读取，不能按未填写处理。请重新读取完整快照。</p>
    <template v-else>
      <p>团队时区：{{ value.timeZone ?? '未配置 / 未知' }}</p>
      <p v-if="!value.availability.length">可合作时段：未填写 / 未知，不代表全天可用。</p>
      <ul v-else>
        <li v-for="(slot, index) in value.availability" :key="index">
          {{ weekdays[slot.weekday - 1] }} {{ minuteLabel(slot.startMinute) }}～{{
            minuteLabel(slot.endMinute)
          }}
          · 有效日期 {{ slot.validFrom ?? '开始不限' }} 至
          {{ slot.validTo ?? '结束不限' }}（首尾包含）
        </li>
      </ul>
    </template>
  </section>
</template>
