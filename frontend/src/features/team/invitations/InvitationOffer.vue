<script setup lang="ts">
import { RouterLink } from 'vue-router'
import type { PublicRecruitmentDetail } from '../public/types'
import type { PublicCompetition } from '../../competition/moderation/types'
defineProps<{ offer: PublicRecruitmentDetail; source: PublicCompetition }>()
</script>
<template>
  <section class="invitation-offer">
    <h3>当前已审招募：{{ offer.team.name }}</h3>
    <p>{{ source.content.title }} · 招募版本 {{ offer.team.recruitmentVersion }}</p>
    <p>
      当前成员 {{ offer.team.memberCount }}/{{ offer.team.capacity }} 人（含队长）；邀请不预留席位。
    </p>
    <h4>赛事资格原文</h4>
    <p class="team-text">
      {{ source.content.eligibilityText || '资格资料尚待核实，请查看赛事来源。' }}
    </p>
    <RouterLink :to="`/competitions/${offer.team.scopeId}`">查看赛事及官方来源</RouterLink>
    <ul>
      <li v-for="position in offer.positions" :key="position.code">
        <strong>{{ position.title }}（{{ position.code }}）</strong> · 目标{{
          position.targetCount
        }}人
        <p>{{ position.requirementsText || '未补充岗位说明' }}</p>
        <p v-for="skill in position.skills" :key="skill.skillId">
          {{ skill.name }} · 等级{{ skill.requiredLevel }}/5 ·
          {{ skill.hardRequired ? '硬要求' : '偏好' }}
        </p>
      </li>
    </ul>
    <p>站内入队不代表官方报名，资料声明不等于官方资格核验。</p>
  </section>
</template>
