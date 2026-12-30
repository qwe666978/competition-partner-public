<script setup lang="ts">
import type { SourceSummary } from './source-api'
defineProps<{ source: SourceSummary }>()
</script>
<template>
  <section class="publication-preview">
    <h3>站内来源摘要</h3>
    <p class="resume-text">
      {{ source.sourceType === 'SITE_MEMBERSHIP' ? '存在站内成员历史' : '用户自述关联' }} ·
      {{ source.competitionTitle }}
    </p>
    <p>仅说明站内关联，不证明官方报名、实际参赛、角色、成果或获奖。</p>
  </section>
</template>
