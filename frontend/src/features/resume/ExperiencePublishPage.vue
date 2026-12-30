<script setup lang="ts">
import NavigationGroup from '../../components/NavigationGroup.vue'
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { publicResumeApi } from './public-resume-api'
import { publicationFields } from './publication-api'
import { usePublicResumeEditor } from './usePublicResumeEditor'
import ReadState from '../competition/moderation/ReadState.vue'
import ReviewWriteControls from './ReviewWriteControls.vue'
import PublicResumeContent from './PublicResumeContent.vue'
import ResumeSourceContent from './ResumeSourceContent.vue'
import ResumeVerificationContent from './ResumeVerificationContent.vue'
import './resume.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? '')),
  action = ref('publish')
const editor = usePublicResumeEditor(
  () => publicResumeApi.context(id.value),
  () => id.value,
  () => false,
)
const { data, session, loading, error, status, command, discard, requestRead, reread, retry } =
  editor
const canPublish = computed(
  () =>
    !!data.value &&
    data.value.profile.available &&
    data.value.preview.settings.state === 'PREPARED' &&
    (!data.value.source?.enabled || data.value.source.state === 'READY') &&
    (!data.value.verification?.enabled || data.value.verification.state === 'READY') &&
    (!data.value.awardVerification?.selections.length ||
      (data.value.awardVerification.contentVersion === data.value.preview.currentVersion &&
        (!data.value.preview.settings.fields.includes('AWARDS') ||
          data.value.awardVerification.state === 'READY'))) &&
    !data.value.entry.publicAvailable,
)
const canWithdraw = computed(
  () => !!data.value && data.value.entry.version > 0 && data.value.entry.enabled,
)
const disabled = computed(
  () =>
    !data.value ||
    !!error.value ||
    loading.value ||
    command.state.busy ||
    command.state.done ||
    command.state.blocked ||
    command.state.uncertain ||
    data.value.entry.version >= Number.MAX_SAFE_INTEGER,
)
const labels = {
  NOT_PUBLISHED: '尚未发布',
  WITHDRAWN: '已撤回',
  PAGE_DISABLED: '总开关或账号资格不满足',
  RECONFIRM_REQUIRED: '旧授权已失效，需重新确认',
  CONTENT_CHANGED: '内容已更新，旧发布已失效',
  SETTINGS_CHANGED: '字段设置已变化，旧发布已失效',
  PUBLISHED: '当前版本已公开',
}
watch(data, (v) => {
  action.value = v?.entry.enabled ? 'withdraw' : 'publish'
  command.state.confirmed = false
})
watch(action, () => {
  command.state.confirmed = false
})
async function perform() {
  if (
    disabled.value ||
    !command.state.confirmed ||
    !data.value ||
    (action.value === 'publish' ? !canPublish.value : !canWithdraw.value)
  )
    return
  const c = data.value,
    target = id.value,
    publish = action.value === 'publish'
  const input = publish
    ? {
        expectedVersion: c.entry.version,
        expectedProfileVersion: c.profile.version,
        expectedContentVersion: c.preview.currentVersion,
        expectedSettingsVersion: c.preview.settings.version,
        expectedSourceSettingsVersion: c.source?.version ?? 0,
        expectedVerificationSettingsVersion: c.verification?.version ?? 0,
        expectedAwardVerificationSettingsVersion: c.awardVerification?.version ?? 0,
        policyVersion: 'PUBLIC_RESUME_V1' as const,
        consentAccepted: true as const,
      }
    : { expectedVersion: c.entry.version }
  await command.run(async (key) => {
    await publicResumeApi.writeEntry(target, input, key, publish)
    return `${publish ? '发布' : '撤回'}回执已确认。请重新读取核对当前状态；回执不代表此刻仍然公开。`
  })
}
</script>
<template>
  <div class="page-container account-page resume-page">
    <div class="breadcrumb">
      <RouterLink :to="`/account/experiences/${id}`">经历详情</RouterLink><span>/</span
      ><span>真实发布与撤回</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>真实发布与撤回</h1>
        <p>发布后游客可访问和转发。只展示你明确确认的当前版本字段。</p>
      </div>
      <ElButton :disabled="loading || command.state.busy" @click="requestRead"
        >重新读取发布状态</ElButton
      >
    </div>
    <section v-if="discard" class="form-card" role="alert">
      <p>重新读取会放弃本页确认和原请求重试记录，不会撤销服务器可能已完成的操作。</p>
      <ElButton @click="reread">确认放弃并重新读取</ElButton
      ><ElButton @click="discard = false">保留本页确认</ElButton>
    </section>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.user ? requestRead() : retry()"
    >
      <section v-if="data || command.state.done" class="form-card resume-content">
        <template v-if="data && !command.state.done">
          <h2 class="resume-title">{{ data.preview.title }}</h2>
          <p role="status">本次读取：{{ labels[data.entry.state] }}</p>
          <p>
            内容第 {{ data.preview.currentVersion }} 版 · 已选字段：标题、领域{{
              data.preview.settings.fields.map((f) => '、' + publicationFields[f]).join('')
            }}
          </p>
          <p>
            仅独立授权且当前有效的来源、核验摘要随本次确认公开。材料和私有审核说明不公开。请检查自填文字；撤回不能收回已有副本。
          </p>
          <p v-if="!data.profile.available">请先确认公开名和账号总开关。</p>
          <p v-if="data.preview.settings.state !== 'PREPARED'">
            字段准备尚未绑定当前版本，请先核对私有预览。
          </p>
          <NavigationGroup title="来源与核验准备（可选）" name="publication-settings"
            ><nav class="resume-link-nav">
              <RouterLink
                :to="`/account/experiences/${id}/award-verification-publication`"
                class="text-link"
                >准备奖项核验摘要授权</RouterLink
              >
              <RouterLink
                :to="`/account/experiences/${id}/verification-publication`"
                class="text-link"
                >准备核验摘要授权</RouterLink
              >
              <RouterLink :to="`/account/experiences/${id}/source-publication`" class="text-link"
                >准备来源摘要授权</RouterLink
              >
              <RouterLink to="/account/resume-publication" class="text-link"
                >管理公开履历总开关</RouterLink
              ><RouterLink :to="`/account/experiences/${id}/publication`" class="text-link"
                >准备字段与私有预览</RouterLink
              >
            </nav></NavigationGroup
          >
          <p v-if="data.awardVerification" role="status">
            本次奖项核验准备：{{ data.awardVerification.selections.length }} 项；{{
              data.preview.settings.fields.includes('AWARDS')
                ? '已选择公开奖项字段，发布时还会核对逐项资格。'
                : '未选择公开奖项字段，不会展示任何奖项或奖项核验摘要。'
            }}
          </p>
          <p
            v-if="
              data.awardVerification?.selections.length && data.awardVerification.state !== 'READY'
            "
            role="alert"
          >
            奖项核验选择需重新核对；可返回准备页清空或重新选择。内容版本变化时不能沿用旧授权。
          </p>
          <p v-if="data.verification?.enabled && data.verification.state !== 'READY'" role="alert">
            核验准备已失效，请核对当前结论或关闭核验授权后再发布。
          </p>
          <ResumeVerificationContent
            v-if="data.verification?.verification"
            :verification="data.verification.verification"
          />
          <p v-if="data.source?.enabled && data.source.state !== 'READY'" role="alert">
            来源准备已失效，请重新核对或关闭来源授权后再发布。
          </p>
          <ResumeSourceContent v-if="data.source?.source" :source="data.source.source" />
          <form class="resume-form" @submit.prevent="perform">
            <fieldset :disabled="disabled">
              <label
                >本次操作<select v-model="action" class="native-control">
                  <option value="publish" :disabled="!canPublish">发布当前准备版本</option>
                  <option value="withdraw" :disabled="!canWithdraw">撤回这条经历</option>
                </select></label
              >
            </fieldset>
            <ReviewWriteControls
              :command="command"
              :disabled="disabled || (action === 'publish' ? !canPublish : !canWithdraw)"
              :label="action === 'publish' ? '确认发布此版本' : '确认撤回此经历'"
              confirmation="我已核对当前版本、字段和操作范围"
              @confirm="command.state.confirmed = $event"
              @perform="perform"
            />
          </form>
          <RouterLink
            v-if="data.entry.publicAvailable && !command.state.blocked && !command.state.uncertain"
            :to="`/resumes/${data.profile.publicId}`"
            class="text-link"
            >查看当前游客履历页</RouterLink
          >
          <section
            v-if="data.preview.content && !command.state.blocked && !command.state.uncertain"
            class="publication-preview"
          >
            <h2>本次准备内容（本人核对）</h2>
            <PublicResumeContent :content="data.preview.content" />
          </section>
        </template>
        <ReviewWriteControls v-else :command="command" label="确认操作" confirmation="" />
        <nav class="resume-link-nav">
          <RouterLink :to="`/account/experiences/${id}`" class="text-link">返回经历详情</RouterLink>
        </nav>
      </section>
    </ReadState>
  </div>
</template>
