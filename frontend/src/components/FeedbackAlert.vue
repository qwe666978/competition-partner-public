<script setup lang="ts">
import { ElAlert } from 'element-plus'

defineProps<{ message: string; type?: 'error' | 'success' | 'warning' | 'info' }>()
</script>

<template>
  <ElAlert
    v-if="message"
    :title="message"
    :type="type ?? 'error'"
    :closable="false"
    show-icon
    role="status"
    class="feedback-alert"
  />
</template>
