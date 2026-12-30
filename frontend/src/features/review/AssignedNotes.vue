<script setup lang="ts">
import { usePageRead } from '../competition/moderation/usePageRead'
import { readData, displayTime } from '../../api/workspace'
const props = defineProps<{ id: string }>()
const { loading, error, data, retry } = usePageRead(
  () =>
    readData<{ text: string; createdAt: string }[]>(
      '/admin/review-appeal-tasks/' + encodeURIComponent(props.id) + '/notes',
    ),
  { private: true, reviewer: true, key: () => props.id },
)
</script>
<template>
  <div>
    <p v-if="loading">核对补充授权…</p>
    <p v-else-if="error" role="alert">{{ error }} <button @click="retry">重试</button></p>
    <template v-else-if="data">
      <p v-if="!data.length">没有可读取的补充说明。</p>
      <p v-for="(item, i) in data" :key="i">{{ displayTime(item.createdAt) }} · {{ item.text }}</p>
    </template>
  </div>
</template>
