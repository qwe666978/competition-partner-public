<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { sourceApi } from './source-api'
import { publicationApi } from './publication-api'
import { usePublicResumeEditor } from './usePublicResumeEditor'
import ReadState from '../competition/moderation/ReadState.vue'
import ReviewWriteControls from './ReviewWriteControls.vue'
import ResumeSourceContent from './ResumeSourceContent.vue'
import './resume.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? '')),
  enabled = ref(false)
const editor = usePublicResumeEditor(
  async () => ({
    content: await publicationApi.context(id.value),
    settings: await sourceApi.read(id.value),
  }),
  () => id.value,
  (): boolean => !!editor.data.value && enabled.value !== editor.data.value.settings.enabled,
)
const { data, session, loading, error, status, command, discard, requestRead, reread, retry } =
  editor
const disabled = computed(
  () =>
    !data.value ||
    loading.value ||
    !!error.value ||
    command.state.busy ||
    command.state.done ||
    command.state.blocked ||
    command.state.uncertain ||
    data.value.settings.version >= Number.MAX_SAFE_INTEGER,
)
watch(data, (v) => {
  enabled.value = v?.settings.enabled ?? false
})
watch(enabled, () => {
  command.state.confirmed = false
})
const labels = {
  DISABLED: '未授权来源公开',
  STALE: '内容已更新，需重新核对来源',
  AGE_RESTRICTED: '当前年龄条件不能开启',
  SOURCE_UNAVAILABLE: '当前来源不可公开，可关闭授权',
  READY: '来源准备完成，仍须确认发布',
}
async function perform() {
  if (disabled.value || !data.value || !command.state.confirmed) return
  const target = id.value
  const input = {
    expectedVersion: data.value.settings.version,
    expectedContentVersion: data.value.content.currentVersion,
    enabled: enabled.value,
    policyVersion: 'RESUME_SOURCE_V1' as const,
    consentAccepted: enabled.value,
  }
  await command.run(async (key) => {
    const r = await sourceApi.save(target, input, key)
    return `来源设置回执已确认，第 ${r.version} 版。准备不等于发布，请重新读取并前往确认发布。`
  })
}
</script>
<template>
  <div class="page-container account-page resume-page publication-settings">
    <h1>来源摘要授权</h1>
    <p>默认关闭。仅公开关联类型和赛事标题，不公开团队名、队友、成员时间、编号或材料。</p>
    <p>保存会使原发布需要重新确认；赛事来源失效时只隐藏摘要，不自动换用新版来源。</p>
    <ElButton :disabled="loading || command.state.busy" @click="requestRead"
      >重新读取来源设置</ElButton
    >
    <section v-if="discard" role="alert">
      <p>重新读取会放弃本页未保存内容和原请求恢复记录。</p>
      <ElButton @click="reread">确认放弃并重新读取</ElButton
      ><ElButton @click="discard = false">取消</ElButton>
    </section>
    <ReadState
      :loading="loading"
      :error="error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.user ? requestRead() : retry()"
    >
      <section v-if="data || command.state.done" class="form-card resume-content">
        <template v-if="data && !command.state.done">
          <h2>{{ data.content.title }}</h2>
          <p role="status">{{ labels[data.settings.state] }}</p>
          <form class="resume-form" @submit.prevent="perform">
            <fieldset :disabled="disabled">
              <label class="publication-choice"
                ><input v-model="enabled" type="checkbox" />允许发布当前版本的来源摘要</label
              >
            </fieldset>
            <ResumeSourceContent v-if="data.settings.source" :source="data.settings.source" />
            <ReviewWriteControls
              :command="command"
              :disabled="disabled"
              label="保存来源准备"
              confirmation="我已核对来源公开范围，确认本次设置"
              @confirm="command.state.confirmed = $event"
              @perform="perform"
            />
          </form>
        </template>
        <ReviewWriteControls v-else :command="command" label="保存来源准备" confirmation="" />
      </section>
    </ReadState>
    <nav class="resume-link-nav">
      <RouterLink :to="`/account/experiences/${id}/publish`" class="text-link"
        >前往确认发布</RouterLink
      ><RouterLink :to="`/account/experiences/${id}`" class="text-link">返回经历详情</RouterLink>
    </nav>
  </div>
</template>
