<script setup lang="ts">
import { reviewLabel, type OwnerStatus } from './owner-status'
defineProps<{ status: OwnerStatus }>()
</script>

<template>
  <span class="experience-status">
    <span :class="{ 'is-published': status.publiclyVisible }">{{
      status.publiclyVisible ? '已公开所选字段' : '当前未公开'
    }}</span>
    <span>{{ reviewLabel(status) }}</span>
  </span>
</template>

<style scoped>
.experience-status {
  display: inline-flex;
  align-items: baseline;
  flex-wrap: wrap;
  column-gap: 0.85em;
  color: #52617a;
}
.is-published {
  color: #096a53;
  font-weight: 600;
}
</style>
