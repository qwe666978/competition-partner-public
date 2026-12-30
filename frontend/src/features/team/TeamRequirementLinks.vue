<script setup lang="ts">
import { RouterLink } from 'vue-router'
import { esportsEnabled } from '../release/features'

defineProps<{ teamId: string; category?: string }>()
</script>

<template>
  <nav class="requirements action-rows" aria-label="团队和岗位设置">
    <div>
      <strong>团队约定</strong>
      <RouterLink :to="`/account/teams/${teamId}/matching`">目标与偏好</RouterLink>
      <RouterLink :to="`/account/teams/${teamId}/schedule`">可合作时间</RouterLink>
    </div>
    <div>
      <strong>岗位要求</strong>
      <RouterLink :to="`/account/teams/${teamId}/position-time`">共同时间</RouterLink>
      <template
        v-if="
          !category || ['ACADEMIC', 'TECHNOLOGY', 'ENTREPRENEURSHIP', 'ARTS'].includes(category)
        "
      >
        <RouterLink :to="`/account/teams/${teamId}/position-cooperation`">合作方式</RouterLink>
        <RouterLink :to="`/account/teams/${teamId}/position-experience`">经验期望</RouterLink>
        <RouterLink :to="`/account/teams/${teamId}/position-location`">地点条件</RouterLink>
      </template>
    </div>
    <div v-if="!category || category === 'SPORTS'">
      <strong>体育专项</strong>
      <RouterLink :to="`/account/teams/${teamId}/sport`">运动项目</RouterLink>
      <RouterLink :to="`/account/teams/${teamId}/sport-venues`">体育场地</RouterLink>
      <RouterLink :to="`/account/teams/${teamId}/position-sport`">岗位位置</RouterLink>
      <RouterLink :to="`/account/teams/${teamId}/position-sport-level`">水平要求</RouterLink>
    </div>
    <div v-if="esportsEnabled && (!category || category === 'ESPORTS')">
      <strong>电竞专项</strong>
      <RouterLink :to="`/account/teams/${teamId}/game`">游戏</RouterLink>
      <RouterLink :to="`/account/teams/${teamId}/game-platform`">平台</RouterLink>
      <RouterLink :to="`/account/teams/${teamId}/game-region`">区服</RouterLink>
      <RouterLink :to="`/account/teams/${teamId}/game-jobs`">位置与段位</RouterLink>
    </div>
  </nav>
</template>
