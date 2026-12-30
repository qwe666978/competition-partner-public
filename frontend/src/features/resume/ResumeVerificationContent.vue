<script setup lang="ts">
import type { VerificationSummary } from './verification-api'
defineProps<{ verification: VerificationSummary }>()
</script>
<template>
  <section class="publication-preview">
    <h3>平台材料审核摘要</h3>
    <p class="resume-text">{{ verification.statement }}</p>
    <p>仅针对指定版本整条经历的所选材料，不代表主办方确认、官方报名或所有自述均属实。</p>
  </section>
</template>
