<script setup lang="ts">
import type { CompetitionCategory } from '../drafts/types'
import type { DiscoveryFilters } from './types'
import { registrationLabels } from './search'
import { eventProgressLabels } from '../progress/labels'
import DeadlineRange from './DeadlineRange.vue'
const model = defineModel<DiscoveryFilters>({ required: true })
defineProps<{ categories: CompetitionCategory[] }>()
function selectMode() {
  if (model.value.entryMode === 'INDIVIDUAL') model.value.teamCreatable = ''
}
</script>
<template>
  <div class="discovery-filters">
    <label
      >关键词<input v-model="model.q" type="search" placeholder="标题、系列、主办方或赛道"
    /></label>
    <label
      >竞赛分类<select v-model="model.categoryCode">
        <option value="">全部分类</option>
        <option v-for="category in categories" :key="category.code" :value="category.code">
          {{ category.name }}
        </option>
      </select></label
    >
    <label
      >参赛方式<select v-model="model.entryMode" @change="selectMode">
        <option value="">全部参赛方式</option>
        <option value="INDIVIDUAL">个人赛</option>
        <option value="TEAM">团队赛</option>
      </select></label
    >
    <label
      >举办方式<select v-model="model.locationMode">
        <option value="">全部举办方式</option>
        <option value="ONLINE">线上</option>
        <option value="OFFLINE">线下</option>
        <option value="HYBRID">线上与线下</option>
      </select></label
    >
    <label>地点关键词<input v-model="model.location" placeholder="按赛事已填地点文字查找" /></label>
    <label
      >赛事进行状态（已审来源记录）<select
        v-model="model.eventProgress"
        aria-label="赛事进行状态（已审来源记录）"
      >
        <option value="">全部进行状态</option>
        <option v-for="(label, value) in eventProgressLabels" :key="value" :value="value">
          {{ label }}
        </option>
      </select></label
    >
    <label
      >报名时间状态<select v-model="model.registrationStatus">
        <option value="">全部时间状态</option>
        <option v-for="(label, value) in registrationLabels" :key="value" :value="value">
          {{ label }}
        </option>
      </select></label
    >
    <label
      >排序<select v-model="model.sort">
        <option value="VERIFIED_DESC">最近平台审核</option>
        <option value="DEADLINE_ASC">报名截止从近到远</option>
      </select></label
    >
    <label class="team-filter">
      <input
        v-model="model.teamCreatable"
        type="checkbox"
        true-value="true"
        false-value=""
        :disabled="model.entryMode === 'INDIVIDUAL' && model.teamCreatable !== 'true'"
      />
      只看可建队
    </label>
    <DeadlineRange v-model:from="model.closesFrom" v-model:before="model.closesBefore" />
  </div>
</template>
