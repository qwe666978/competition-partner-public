<script setup lang="ts">
import { domains } from './model'
import type { EventReference } from './event-link-model'
defineProps<{ association: EventReference | null }>()
</script>
<template>
  <div v-if="association">
    <p><strong>用户自述赛事引用 · 未核验</strong></p>
    <dl class="resume-details">
      <dt>所引用赛事</dt>
      <dd>
        {{ association.competitionTitle }} ·
        {{ domains[association.categoryCode as keyof typeof domains] }}
      </dd>
      <dt>届次与赛道</dt>
      <dd>{{ association.editionName }} · {{ association.scopeName ?? '主赛道' }}</dd>
      <dt>来源记录</dt>
      <dd>
        届次赛道 #{{ association.scopeId }} · 已选来源版本 #{{ association.competitionRevisionId }}
      </dd>
      <dt>首次建立此引用</dt>
      <dd>{{ new Date(association.linkedAt).toLocaleString('zh-CN', { hour12: false }) }}</dd>
    </dl>
    <p>赛事信息已审核，不等于你的参赛事实已核验；不证明官方报名、参赛或获奖。</p>
  </div>
  <p v-else>该版本未独立引用站内赛事，不代表没有参赛经历。</p>
</template>
