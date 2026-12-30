<script setup lang="ts">
import { describe } from '../../matching/esports/api'
import { RouterLink } from 'vue-router'
import { formatTime } from '../../competition/moderation/actionKeys'
import type { PublicRecruitmentDetail } from './types'
import { cooperationLabel } from './display'
defineProps<{ recruitment: PublicRecruitmentDetail }>()
</script>
<template>
  <section class="form-card public-recruitment-content">
    <h2>{{ recruitment.team.name }}</h2>
    <p class="public-recruitment-meta">
      <span
        >站内有效成员 {{ recruitment.team.memberCount }}/{{
          recruitment.team.capacity
        }}
        人（含队长）</span
      >
      <span
        >{{ cooperationLabel(recruitment.team.cooperationMode)
        }}<template v-if="recruitment.team.cityText">
          · {{ recruitment.team.cityText }}</template
        ></span
      >
    </p>
    <p>招募截止 {{ formatTime(recruitment.team.recruitmentDeadline) }}</p>
    <p>平台审核通过时间 {{ formatTime(recruitment.team.approvedAt) }}，不代表主办方资格确认。</p>
    <p>
      依据赛事修订 #{{ recruitment.team.competitionRevisionId }} ·
      <RouterLink :to="`/competitions/${recruitment.team.scopeId}`" class="text-link"
        >查看关联赛事及官方入口</RouterLink
      >
    </p>
    <h3>合作目标</h3>
    <p class="public-recruitment-text">{{ recruitment.team.goal }}</p>
    <p v-if="recruitment.gameContext">
      游戏、平台与区服 ·
      {{
        [
          recruitment.gameContext.gameName,
          recruitment.gameContext.platformName,
          recruitment.gameContext.regionName,
        ]
          .filter(Boolean)
          .join(' / ')
      }}
    </p>
    <h3>岗位与要求</h3>
    <section
      v-for="position in recruitment.positions"
      :key="position.code"
      class="public-recruitment-position"
    >
      <h4>
        {{ position.title }} · 目标 {{ position.targetCount }} 人<template
          v-if="position.code === recruitment.captainPositionCode"
        >
          · 含队长主岗位</template
        >
      </h4>
      <p class="public-recruitment-text">
        {{ position.requirementsText || '未填写额外岗位说明。' }}
      </p>
      <p v-if="position.esportsRequirement">
        电竞要求 · {{ describe(position.esportsRequirement) }}
      </p>
      <ul v-if="position.skills.length">
        <li v-for="skill in position.skills" :key="skill.skillId">
          {{ skill.name }} · 要求等级 {{ skill.requiredLevel }}/5 · 重要度 {{ skill.importance }}/10
          · {{ skill.hardRequired ? '岗位硬要求' : '岗位参考要求' }}
        </li>
      </ul>
      <p v-else>未填写技能标签，仍须核对岗位说明。</p>
      <RouterLink
        :to="{
          path: `/teams/${encodeURIComponent(recruitment.team.id)}/positions/${encodeURIComponent(position.code)}/preview`,
          query: { expectedRecruitmentVersion: String(recruitment.team.recruitmentVersion) },
        }"
        class="text-link"
        >查看此岗位匹配预览</RouterLink
      >
    </section>
    <p class="public-recruitment-note">
      人数和岗位要求是站内招募信息，不表示官方报名或获奖。申请须经队长批准才建立站内成员关系；重新读取时，已失效招募会停止展示。
    </p>
    <RouterLink :to="`/competitions/${recruitment.team.scopeId}/teams`" class="text-link"
      >查看同赛事招募</RouterLink
    >
  </section>
</template>
