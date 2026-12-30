<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { migrationApi } from './api'
import type { MigrationRequest } from './types'
import {
  adjustmentLabel,
  blockerLabel,
  consistentContext,
  migrationReady,
  migrationRequest,
} from './rules'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { actionKeys, formatTime } from '../../competition/moderation/actionKeys'
import ReadState from '../../competition/moderation/ReadState.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { ApiError, errorMessage } from '../../../api/http'
import '../team.css'
import './migration.css'

const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const { session, data, loading, error, status, capture, current, reload, retry } = usePageRead(
  () => migrationApi.context(id.value),
  { private: true, key: () => id.value },
)
const reason = ref(''),
  confirmed = ref(false),
  acknowledged = ref(false)
const busy = ref(false),
  blocked = ref(false),
  saved = ref(false),
  feedback = ref('')
const uncertain = ref<MigrationRequest | null>(null),
  keys = actionKeys()
const ready = computed(
  () => !!data.value && data.value.team.id === id.value && migrationReady(data.value),
)
const disabled = computed(
  () =>
    busy.value || blocked.value || saved.value || loading.value || !!error.value || !session.user,
)
const successful = computed(
  () => saved.value && !error.value && data.value?.preview.blockers.includes('SOURCE_UNCHANGED'),
)
watch([id, () => session.user?.id, () => session.authGeneration], () => {
  reason.value = feedback.value = ''
  confirmed.value = acknowledged.value = busy.value = blocked.value = saved.value = false
  uncertain.value = null
  keys.clear()
})
watch([reason, data], () => {
  confirmed.value = acknowledged.value = false
})
watch(status, (code) => {
  if ([401, 403, 404].includes(code)) {
    data.value = null
    reason.value = ''
    confirmed.value = acknowledged.value = false
    uncertain.value = null
    keys.clear()
  }
})
async function refresh() {
  if (busy.value) return
  const snapshot = capture(),
    pending = uncertain.value
  confirmed.value = acknowledged.value = false
  await reload()
  if (!current(snapshot)) return
  if ([401, 403, 404].includes(status.value)) {
    data.value = null
    reason.value = ''
    uncertain.value = null
    keys.clear()
  }
  if (!error.value) {
    blocked.value = false
    uncertain.value = null
    if (saved.value) feedback.value = '迁移已保存。请核对并编辑私有草稿，再单独提交审核。'
    else if (pending)
      feedback.value =
        '已重新预检。上次操作未取得回执，请按当前绑定来源核对草稿，不要把预检结果当作成功回执。'
    else feedback.value = ''
  }
}
async function migrate() {
  if (!data.value || disabled.value) return
  if (!uncertain.value && (!ready.value || !confirmed.value || !acknowledged.value)) return
  let body: MigrationRequest
  try {
    body = uncertain.value ?? migrationRequest(data.value, reason.value)
  } catch (cause) {
    feedback.value = errorMessage(cause)
    return
  }
  const snapshot = capture()
  busy.value = true
  feedback.value = ''
  try {
    await migrationApi.migrate(
      id.value,
      body,
      keys.forRequest('team-source-migrate', id.value, body),
    )
    if (!current(snapshot)) return
    saved.value = true
    uncertain.value = null
    confirmed.value = acknowledged.value = false
    await reload()
    if (current(snapshot))
      feedback.value = error.value
        ? '迁移已保存，但最新状态尚未读取。请重新预检，不要重复提交。'
        : '迁移已保存。请核对并编辑私有草稿，再单独提交审核。'
  } catch (cause) {
    if (!current(snapshot)) return
    feedback.value = errorMessage(cause)
    const code = cause instanceof ApiError ? cause.status : 0
    if ([401, 403, 404].includes(code)) {
      status.value = code
      error.value = feedback.value
      data.value = null
      reason.value = ''
      confirmed.value = acknowledged.value = false
      uncertain.value = null
      keys.clear()
    } else if (code === 409) {
      blocked.value = true
      uncertain.value = null
      confirmed.value = acknowledged.value = false
    } else if (!code || code >= 500) uncertain.value = body
  } finally {
    if (current(snapshot)) busy.value = false
  }
}
</script>

<template>
  <div class="page-container account-page moderation-page source-migration-page">
    <div class="breadcrumb">
      <RouterLink to="/account/teams">我的团队</RouterLink><span>/</span
      ><RouterLink :to="`/account/teams/${id}`">团队详情</RouterLink><span>/</span
      ><span>更新赛事来源</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>更新团队赛事来源</h1>
        <p>只更新同届次、同赛道来源；成员、岗位和建队历史保留。</p>
      </div>
      <ElButton :disabled="busy || loading" @click="refresh">重新预检来源</ElButton>
    </div>
    <FeedbackAlert
      :message="feedback"
      :type="successful ? 'success' : saved || uncertain ? 'warning' : 'error'"
    />
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.user ? refresh() : retry()"
    >
      <section v-if="data" class="form-card team-content migration-content">
        <h2>{{ data.team.name }}</h2>
        <p>当前有效成员 {{ data.team.memberCount }} 人（含队长）。</p>
        <dl class="migration-facts">
          <dt>建队时来源</dt>
          <dd>#{{ data.team.creationCompetitionRevisionId ?? '待核对' }}</dd>
          <dt>当前工作稿来源</dt>
          <dd>#{{ data.preview.boundRevisionId }}</dd>
          <dt>本次可比较的已审来源</dt>
          <dd>
            {{
              data.preview.latestPublicSource
                ? `#${data.preview.latestPublicSource.revisionId}`
                : '暂无公开来源'
            }}
          </dd>
        </dl>
        <p v-if="!consistentContext(data) || data.team.id !== id" role="alert">
          多次读取的团队或赛事版本不一致，请重新预检，当前不能提交。
        </p>
        <p v-if="data.sourceError" role="alert">
          新版赛事详情读取失败：{{ data.sourceError }}。请重新预检后再确认。
        </p>
        <section v-if="data.source" aria-labelledby="migration-source-title">
          <h3 id="migration-source-title">核对新版赛事与资格</h3>
          <p>{{ data.source.content.title }} · 已审第{{ data.source.revisionNo }}版</p>
          <p class="team-text">
            {{ data.source.content.eligibilityText || '资格说明尚未明确，请查看官方原文。' }}
          </p>
          <p>
            人数范围 {{ data.source.content.minMembers ?? '未知' }}～{{
              data.source.content.maxMembers ?? '未知'
            }}
            人；报名截止 {{ formatTime(data.source.content.registrationClosesAt) }}。
          </p>
          <RouterLink :to="`/competitions/${data.team.scopeId}`" class="text-link"
            >查看赛事详情与官方公告</RouterLink
          >
        </section>
        <section v-if="data.preview.blockers.length" aria-labelledby="migration-blockers-title">
          <h3 id="migration-blockers-title">当前预检结果</h3>
          <ul>
            <li v-for="code in data.preview.blockers" :key="code">{{ blockerLabel(code) }}</li>
          </ul>
        </section>
        <section
          v-if="data.preview.draftAdjustments.length"
          aria-labelledby="migration-adjustments-title"
        >
          <h3 id="migration-adjustments-title">迁移后需要调整的草稿</h3>
          <ul>
            <li v-for="code in data.preview.draftAdjustments" :key="code">
              {{ adjustmentLabel(code) }}
            </li>
          </ul>
        </section>
        <p id="migration-policy" class="team-text">
          迁移会暂停原招募公开和新入队，须重新审核招募后才可能恢复。旧申请和邀请不会换绑，不能用于新版招募入队；已关闭招募不会自动重开。此操作不代表官方报名或资格核验。
        </p>
        <p v-if="data.team.recruitmentStatus === 'CLOSED'" role="status">
          招募目前已关闭，迁移和复审均不会将其重开。
        </p>
        <p v-if="blocked" role="alert">状态已变化，请成功重新预检后再确认。</p>
        <form v-if="(ready || uncertain) && !saved" class="team-form" @submit.prevent="migrate">
          <fieldset :disabled="disabled || !!uncertain" aria-describedby="migration-policy">
            <legend>确认更新来源</legend>
            <label for="migration-reason">迁移原因</label
            ><textarea id="migration-reason" v-model="reason" maxlength="800" rows="3" required />
            <label class="team-confirm"
              ><input
                v-model="acknowledged"
                type="checkbox"
              />我已核对新版官方资格、人数和截止要求</label
            >
            <label class="team-confirm"
              ><input
                v-model="confirmed"
                type="checkbox"
              />我确认迁移来源，并了解旧请求不换绑和招募须重新审核</label
            >
          </fieldset>
          <p v-if="uncertain" role="alert">
            结果尚未确认，已保留原提交内容和操作标识。仅可按原内容重试，或重新预检核对状态。
          </p>
          <ElButton
            native-type="submit"
            type="primary"
            :loading="busy"
            :disabled="
              disabled ||
              (!uncertain &&
                (!confirmed || !acknowledged || !reason.trim() || reason.trim().length > 800))
            "
            >{{ uncertain ? '按原内容重试迁移' : '确认迁移赛事来源' }}</ElButton
          >
        </form>
        <p v-else-if="!saved && !data.preview.blockers.length && !ready" role="status">
          预检数据尚不足以确认迁移，请重新读取核对，不会发送迁移请求。
        </p>
        <p>
          <RouterLink :to="`/account/teams/${id}/submissions`" class="text-link"
            >查看或撤回招募提交</RouterLink
          >
        </p>
        <p>
          <RouterLink :to="`/account/teams/${id}/recruitment`" class="text-link"
            >核对与编辑私有草稿</RouterLink
          >
        </p>
        <RouterLink :to="`/account/teams/${id}`" class="text-link">返回团队详情</RouterLink>
      </section>
    </ReadState>
  </div>
</template>
