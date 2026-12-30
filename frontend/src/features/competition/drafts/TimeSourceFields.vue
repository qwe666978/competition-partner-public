<script setup lang="ts">
import { eventProgressLabels } from '../progress/labels'
import type { DraftContent } from './types'
import { formatTime } from '../moderation/actionKeys'
const model = defineModel<DraftContent>({ required: true })
defineProps<{
  disabled: boolean
  announcementHost: string | null
  registrationHost: string | null
  verifiedAt?: string | null
}>()
const timeFields = [
  { key: 'registrationOpensAt', label: '报名开始时间' },
  { key: 'registrationClosesAt', label: '报名截止时间' },
  { key: 'startsAt', label: '赛事开始时间' },
  { key: 'endsAt', label: '赛事结束时间' },
] as const
</script>

<template>
  <fieldset class="draft-section" :disabled="disabled">
    <legend>时间与来源</legend>
    <label for="draft-event-progress"
      >赛事进行状态记录<select
        id="draft-event-progress"
        v-model="model.eventProgress"
        class="native-control"
      >
        <option v-for="(label, code) in eventProgressLabels" :key="code" :value="code">
          {{ label }}
        </option>
      </select></label
    >
    <p class="draft-hint">
      按来源填写；未记录不等于未开始。更正或清除都须复审，日期不会自动决定官方进行状态。
    </p>
    <p class="draft-hint">
      时间未知可留空，不能据此判断正在报名。时间请写明偏移，例如2026-11-05T09:00:00+08:00，或使用Z表示UTC；公告时区仅记录来源，不转换所填时间。
    </p>
    <label for="draft-registration-suspension"
      >报名暂停记录<select
        id="draft-registration-suspension"
        v-model="model.registrationSuspension"
        class="native-control"
      >
        <option value="UNREPORTED">未记录暂停（按已审时间判断）</option>
        <option value="SUSPENDED">官方公告暂停报名（须审核来源）</option>
      </select></label
    >
    <p class="draft-hint">变更需提交审核；取消标记不保证官方报名恢复开放。</p>
    <div class="draft-grid">
      <label v-for="field in timeFields" :key="field.key" :for="`draft-${field.key}`"
        >{{ field.label
        }}<input
          :id="`draft-${field.key}`"
          v-model="model[field.key]"
          class="native-control"
          placeholder="未知可留空；需带时区"
      /></label>
      <label for="draft-timezone"
        >公告时区 <span>*</span
        ><input
          id="draft-timezone"
          v-model="model.timeZone"
          class="native-control"
          maxlength="100"
          placeholder="Asia/Shanghai"
      /></label>
      <label for="draft-observed"
        >查看来源时间（自述）<input
          id="draft-observed"
          v-model="model.sourceObservedAt"
          class="native-control"
          placeholder="未知可留空；需带时区"
        /><small>不能填未来时间；这不是平台核验时间。</small></label
      >
      <label for="draft-announcement" class="draft-wide"
        >官方公告链接<input
          id="draft-announcement"
          v-model="model.announcementUrl"
          class="native-control"
          maxlength="2048"
          placeholder="https://...，未知可留空"
        /><small v-if="announcementHost">已保存公告域名：{{ announcementHost }}</small></label
      >
      <label for="draft-registration" class="draft-wide"
        >官方报名链接<input
          id="draft-registration"
          v-model="model.registrationUrl"
          class="native-control"
          maxlength="2048"
          placeholder="与公告链接分别填写，未知可留空"
        /><small v-if="registrationHost">已保存报名域名：{{ registrationHost }}</small></label
      >
    </div>
    <p class="draft-hint">
      链接只作文本，不会自动访问或跳转。域名由服务器解析。平台核验时间：{{
        verifiedAt ? formatTime(verifiedAt) : '未核验'
      }}，不等于主办方认证。
    </p>
  </fieldset>
</template>
