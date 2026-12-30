<script setup lang="ts">
import type { AwardVerificationSummary } from './award-verification-api'
defineProps<{ verification: AwardVerificationSummary }>()
</script>
<template>
  <p class="resume-text">{{ verification.statement }}</p>
  <p>仅针对本版本该奖项的所选材料，不代表主办方确认、官方报名或其他奖项及整条经历均属实。</p>
</template>
