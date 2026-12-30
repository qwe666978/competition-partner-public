<script setup lang="ts">
import type { PublicationContent } from './publication-api'
import { domains } from './model'
import type { SourceSummary } from './source-api'
import ResumeSourceContent from './ResumeSourceContent.vue'
import type { VerificationSummary } from './verification-api'
import ResumeVerificationContent from './ResumeVerificationContent.vue'
import type { AwardVerificationSummary } from './award-verification-api'
import AwardVerificationContent from './AwardVerificationContent.vue'
defineProps<{
  content: Omit<PublicationContent, 'awards'> & {
    awards: (PublicationContent['awards'][number] & {
      verification?: AwardVerificationSummary | null
    })[]
    source?: SourceSummary | null
    verification?: VerificationSummary | null
  }
}>()
</script>
<template>
  <h2 class="resume-title">{{ content.title }}</h2>
  <p>
    {{ domains[content.categoryCode as keyof typeof domains] }} · 用户自述，不代表官方参赛或获奖证明
  </p>
  <dl class="resume-details">
    <template v-if="content.roleText !== null"
      ><dt>角色</dt>
      <dd class="resume-text">{{ content.roleText || '未填写' }}</dd></template
    >
    <template v-if="content.resultText !== null"
      ><dt>成果</dt>
      <dd class="resume-text">{{ content.resultText || '未填写' }}</dd></template
    >
    <template v-if="content.startDate !== null"
      ><dt>开始日期</dt>
      <dd>{{ content.startDate }}</dd></template
    >
    <template v-if="content.endDate !== null"
      ><dt>结束日期</dt>
      <dd>{{ content.endDate }}</dd></template
    >
  </dl>
  <ResumeSourceContent v-if="content.source" :source="content.source" />
  <ResumeVerificationContent v-if="content.verification" :verification="content.verification" />
  <template v-if="content.awards.length"
    ><h3>自述奖项</h3>
    <ul class="publication-awards">
      <li v-for="(award, index) in content.awards" :key="index">
        <strong>{{ award.name }}</strong>
        <p>{{ award.levelText || '未填写级别' }} · {{ award.awardedOn ?? '未填写日期' }}</p>
        <AwardVerificationContent v-if="award.verification" :verification="award.verification" />
      </li></ul
  ></template>
</template>
