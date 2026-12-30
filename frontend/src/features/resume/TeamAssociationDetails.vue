<script setup lang="ts">
import { domains } from './model'
import type { TeamAssociation } from './team-link-model'
defineProps<{ association: TeamAssociation | null }>()
const time = (v: string) => new Date(v).toLocaleString('zh-CN', { hour12: false })
</script>
<template>
  <div v-if="association">
    <p><strong>站内成员关系记录</strong> · 仅证明成员历史，角色、成果与奖项仍是用户自述。</p>
    <dl class="resume-details">
      <dt>已审赛事来源</dt>
      <dd>
        {{ association.competitionTitle }} ·
        {{ domains[association.categoryCode as keyof typeof domains] }}
      </dd>
      <dt>团队与届次赛道</dt>
      <dd>
        团队 #{{ association.teamId }} · 届次赛道 #{{ association.scopeId }} · 赛事来源版本 #{{
          association.competitionRevisionId
        }}
      </dd>
      <dt>本人成员记录</dt>
      <dd>#{{ association.membershipId }} · 加入时间：{{ time(association.joinedAt) }}</dd>
      <dt>关联时记录的离开时间</dt>
      <dd>
        {{
          association.leftAtSnapshot
            ? time(association.leftAtSnapshot)
            : '尚未记录；不表示现在仍在队'
        }}
      </dd>
      <dt>首次建立此关联</dt>
      <dd>{{ time(association.linkedAt) }}</dd>
    </dl>
  </div>
  <p v-else>该版本未关联站内团队，不代表未参赛或没有团队经历。</p>
</template>
