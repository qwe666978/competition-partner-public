<script setup lang="ts">
import EventProgressNotice from '../progress/EventProgressNotice.vue'
import { computed, inject } from 'vue'
import { competitionPreview, offerExplanation } from '../../assistant/context'
import { ElButton } from 'element-plus'
import { RouterLink, useRoute } from 'vue-router'
import { moderationApi } from './api'
import { formatTime } from './actionKeys'
import { usePageRead } from './usePageRead'
import ReadState from './ReadState.vue'
import CompetitionSnapshot from './CompetitionSnapshot.vue'
import FavoriteButton from '../discovery/FavoriteButton.vue'
import { registrationText, useTeamCreation } from '../discovery/participation'
import OfficialLinks from '../links/OfficialLinks.vue'
import { categories as matchingCategories } from '../../matching/recommendations/api'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const { data, session, loading, error, status, errorCode, reload } = usePageRead(
  () => moderationApi.publicDetail(id.value),
  { key: () => id.value },
)
const { teamEvent, block, eligible, registrationStatus } = useTeamCreation(data)
const explain = inject(offerExplanation, null)
const summary = computed(() =>
  data.value
    ? competitionPreview(
        data.value.content.categoryCode,
        data.value.content.entryMode,
        registrationStatus.value,
        data.value.content.eventProgress,
      )
    : null,
)
const unavailableTitle = computed(() => {
  if (status.value !== 404 || !error.value) return ''
  if (errorCode.value === 'COMPETITION_SUSPENDED') return '赛事信息正在复核'
  if (errorCode.value === 'COMPETITION_ARCHIVED') return '赛事已归档'
  return ''
})
</script>
<template>
  <div class="page-container account-page moderation-page">
    <div class="breadcrumb">
      <RouterLink to="/competitions">已审赛事</RouterLink><span>/</span><span>赛事详情</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>赛事详情</h1>
        <p>站内组队不等于官方报名。参赛资格及最新要求仍应由本人向主办方确认。</p>
      </div>
    </div>
    <section v-if="!loading && unavailableTitle" class="empty-state form-card" role="status">
      <h2>{{ unavailableTitle }}</h2>
      <p>当前停止公开展示。此提示不代表官方取消赛事或报名结果。</p>
      <p>请稍后重新查看；页面不会显示内部处理说明或私有材料。</p>
      <ElButton @click="reload">重新查看</ElButton>
      <RouterLink to="/competitions" class="text-link">返回已审赛事</RouterLink>
    </section>
    <ReadState v-else :loading="loading" :error="error" :status="status" @retry="reload"
      ><section v-if="data" class="form-card">
        <h2 class="event-title">{{ data.content.title }}</h2>
        <p class="draft-state">已公开 · 第{{ data.revisionNo }}版 · 平台审核不是官方认证</p>
        <p>
          {{
            registrationText(
              registrationStatus,
              data.content.registrationOpensAt,
              data.content.registrationClosesAt,
            )
          }}
          <template v-if="data.content.registrationClosesAt">
            · 报名截止 {{ formatTime(data.content.registrationClosesAt) }}
          </template>
        </p>
        <EventProgressNotice :value="data.content.eventProgress" />
        <FavoriteButton :id="id" />
        <ElButton
          v-if="session?.user && explain && summary"
          text
          type="primary"
          @click="explain(summary)"
          >请助手解释报名状态</ElButton
        >
        <div v-if="teamEvent && !eligible" class="creation-unavailable" role="status">
          <button type="button" disabled aria-describedby="creation-reason">创建私有团队</button>
          <span id="creation-reason">{{ block }}</span>
        </div>
        <p v-if="teamEvent">
          <RouterLink :to="`/competitions/${id}/teams`" class="text-link">查看队伍招募</RouterLink>
          <RouterLink
            v-if="eligible && Object.hasOwn(matchingCategories, data.content.categoryCode)"
            :to="{
              path: '/account/recommendations',
              query: { scopeId: data.id, categoryCode: data.content.categoryCode },
            }"
            class="text-link event-recommendations"
            >查看本赛事岗位推荐</RouterLink
          >
        </p>
        <p v-if="eligible">
          <RouterLink :to="`/competitions/${id}/create-team`" class="button-link primary"
            >创建私有团队</RouterLink
          >
        </p>
        <OfficialLinks
          :scope-id="data.id"
          :revision-id="data.revisionId"
          :revision-no="data.revisionNo"
          :links="data.links ?? []"
          :entry-mode="data.content.entryMode"
          :source-verified-at="data.sourceVerifiedAt"
        />
        <CompetitionSnapshot
          embedded
          :identity="data.identity"
          :content="data.content"
          :announcement-host="data.announcementHost"
          :registration-host="data.registrationHost"
          :verified-at="data.sourceVerifiedAt"
        /><RouterLink
          class="text-link"
          :to="{ path: '/account/reports', query: { kind: 'COMPETITION', reference: id } }"
          >举报此赛事</RouterLink
        >
      </section></ReadState
    >
  </div>
</template>
<style scoped>
.event-title {
  overflow-wrap: anywhere;
  font-size: 23px;
  line-height: 1.45;
  margin-bottom: 10px;
}
.event-recommendations {
  margin-left: 20px;
}
.creation-unavailable {
  display: flex;
  align-items: center;
  gap: 16px;
  margin: 16px 0;
  color: #455573;
}
.creation-unavailable button {
  padding: 10px 16px;
  border-radius: 8px;
  border: 1px solid #d5ddec;
  background: #f1f4f9;
  color: #566880;
  cursor: not-allowed;
}
</style>
