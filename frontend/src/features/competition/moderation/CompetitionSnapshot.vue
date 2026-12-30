<script setup lang="ts">
import EventProgressNotice from '../progress/EventProgressNotice.vue'
import type { DraftContent, DraftIdentity } from '../drafts/types'
import { formatTime } from './actionKeys'
defineProps<{
  identity: DraftIdentity
  content: DraftContent
  announcementHost: string | null
  registrationHost: string | null
  verifiedAt?: string | null
  embedded?: boolean
}>()
const entry = (value: string) =>
  ({ UNKNOWN: '待核实', INDIVIDUAL: '个人赛', TEAM: '团队赛' })[value] ?? value
const location = (value: string) =>
  ({ UNKNOWN: '待核实', ONLINE: '线上', OFFLINE: '线下', HYBRID: '线上与线下' })[value] ?? value
</script>
<template>
  <section class="competition-snapshot">
    <h2>{{ embedded ? '比赛要求与来源记录' : content.title }}</h2>
    <EventProgressNotice v-if="!embedded" :value="content.eventProgress" />
    <p v-if="!embedded">
      {{
        content.registrationSuspension === 'SUSPENDED'
          ? '本版本记录：官方公告暂停报名'
          : '本版本未记录暂停；报名仍需核对时间与官方要求'
      }}
    </p>
    <dl class="snapshot-grid">
      <div>
        <dt>系列</dt>
        <dd>{{ identity.seriesName }}</dd>
      </div>
      <div>
        <dt>主办方</dt>
        <dd>{{ identity.organizer }}</dd>
      </div>
      <div>
        <dt>届次</dt>
        <dd>{{ identity.editionName }}</dd>
      </div>
      <div>
        <dt>赛道</dt>
        <dd>{{ identity.scopeName ?? '无独立赛道' }}</dd>
      </div>
      <div class="snapshot-wide">
        <dt>赛事简介</dt>
        <dd>{{ content.summary ?? '尚未填写' }}</dd>
      </div>
      <div class="snapshot-wide">
        <dt>参赛资格说明</dt>
        <dd>{{ content.eligibilityText ?? '尚未填写' }}</dd>
      </div>
      <div>
        <dt>参赛方式与人数</dt>
        <dd>
          {{ entry(content.entryMode) }} · {{ content.minMembers ?? '未知' }}～{{
            content.maxMembers ?? '未知'
          }}人
        </dd>
      </div>
      <div>
        <dt>举办方式及地点</dt>
        <dd>
          {{ location(content.locationMode) }} · {{ content.locationText ?? '未提供地点说明' }}
        </dd>
      </div>
      <div>
        <dt>报名开始</dt>
        <dd>{{ formatTime(content.registrationOpensAt) }}</dd>
      </div>
      <div>
        <dt>报名截止</dt>
        <dd>{{ formatTime(content.registrationClosesAt) }}</dd>
      </div>
      <div>
        <dt>赛事开始</dt>
        <dd>{{ formatTime(content.startsAt) }}</dd>
      </div>
      <div>
        <dt>赛事结束</dt>
        <dd>{{ formatTime(content.endsAt) }}</dd>
      </div>
      <div>
        <dt>公告时区</dt>
        <dd>{{ content.timeZone }}</dd>
      </div>
      <div>
        <dt>提交者查看来源时间（自述）</dt>
        <dd>{{ formatTime(content.sourceObservedAt) }}</dd>
      </div>
      <div class="snapshot-wide">
        <dt>公告链接 · {{ announcementHost ?? '未提供' }}</dt>
        <dd>{{ content.announcementUrl ?? '未提供' }}</dd>
      </div>
      <div class="snapshot-wide">
        <dt>报名链接 · {{ registrationHost ?? '未提供' }}</dt>
        <dd>{{ content.registrationUrl ?? '未提供' }}</dd>
      </div>
      <div class="snapshot-wide">
        <dt>平台审核时间</dt>
        <dd>{{ verifiedAt ? formatTime(verifiedAt) : '尚未通过平台审核' }}</dd>
      </div>
    </dl>
    <p class="draft-hint">
      平台审核不等于主办方认证，也不保证个人符合资格。未知时间不表示正在报名；此处来源为原文记录，请核对地址与域名，自行复制到浏览器访问。
    </p>
  </section>
</template>
