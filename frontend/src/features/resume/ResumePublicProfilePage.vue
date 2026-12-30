<script setup lang="ts">
import SummaryConsent from '../review/SummaryConsent.vue'
const showSummary = ref(false)
import { computed, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { ElButton } from 'element-plus'
import { publicResumeApi, validPublicName } from './public-resume-api'
import { usePublicResumeEditor } from './usePublicResumeEditor'
import ReadState from '../competition/moderation/ReadState.vue'
import ReviewWriteControls from './ReviewWriteControls.vue'
import './resume.css'
const name = ref(''),
  enabled = ref(false)
const editor = usePublicResumeEditor(
  publicResumeApi.profile,
  () => 'public-profile',
  (): boolean => dirty.value,
)
const { data, session, loading, error, status, command, discard, requestRead, reread, retry } =
  editor
const dirty = computed(
  () =>
    !!data.value && (name.value !== data.value.publicName || enabled.value !== data.value.enabled),
)
const disabled = computed(
  () =>
    !data.value ||
    !!error.value ||
    loading.value ||
    command.state.busy ||
    command.state.done ||
    command.state.uncertain ||
    command.state.blocked ||
    data.value.version >= Number.MAX_SAFE_INTEGER,
)
watch(data, (p) => {
  name.value = p?.publicName ?? ''
  enabled.value = p?.enabled ?? false
  command.state.confirmed = false
})
watch([name, enabled], () => {
  command.state.confirmed = false
})
watch(
  [() => session.user?.id, () => session.authGeneration],
  () => {
    name.value = ''
    enabled.value = false
  },
  { flush: 'sync' },
)
async function save() {
  if (
    disabled.value ||
    !command.state.confirmed ||
    !data.value ||
    !validPublicName(name.value, enabled.value)
  )
    return
  const input = {
    expectedVersion: data.value.version,
    publicName: name.value.trim(),
    enabled: enabled.value,
    policyVersion: 'PUBLIC_RESUME_V1' as const,
    consentAccepted: enabled.value,
  }
  await command.run(async (key) => {
    await publicResumeApi.saveProfile(input, key)
    return '公开页设置的保存回执已确认。请重新读取核对当前状态；旧条目不会自动恢复。'
  })
}
</script>
<template>
  <div class="page-container account-page resume-page">
    <div class="page-title-row">
      <div>
        <h1>公开履历总开关</h1>
        <p>这是允许游客访问的公开页。随机链接可转发，不是访问密码。</p>
      </div>
      <ElButton :disabled="loading || command.state.busy" @click="requestRead"
        >重新读取公开页设置</ElButton
      >
    </div>
    <section v-if="discard" class="form-card" role="alert">
      <p>重新读取会放弃本页选择和原请求重试记录，不会撤销服务器可能已保存的设置。</p>
      <ElButton @click="reread">确认放弃并重新读取</ElButton
      ><ElButton @click="discard = false">保留本页选择</ElButton>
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
          <p role="status">
            本次读取：{{
              data.available
                ? '公开页已开启'
                : data.state === 'RECONFIRM_REQUIRED'
                  ? '资格曾发生变化，需要重新确认'
                  : '公开页已关闭'
            }}
          </p>
          <p>
            公开名由你单独填写，不会自动采用私有昵称。开启总开关后，仍须逐条确认经历版本与字段。
          </p>
          <p>关闭总开关会停止后续公开读取；重新开启不会恢复旧条目。已获取的内容或副本无法收回。</p>
          <form class="resume-form" @submit.prevent="save">
            <fieldset :disabled="disabled">
              <label
                >公开名（开启时必填，最多40字）<input
                  v-model="name"
                  class="native-control"
                  autocomplete="off" /></label
              ><label class="resume-confirm"
                ><input v-model="enabled" type="checkbox" />允许游客访问我的公开履历页</label
              >
            </fieldset>
            <p v-if="!validPublicName(name, enabled)" role="alert">
              请填写不含控制字符、最多40字的公开名，开启时不能为空。
            </p>
            <p v-if="dirty">本页选择尚未保存；修改开关不会立即改变服务器状态，请明确确认并保存。</p>
            <ReviewWriteControls
              :command="command"
              :disabled="disabled || !validPublicName(name, enabled)"
              label="保存公开页设置"
              confirmation="我了解游客可见及关闭范围，确认本次公开页设置"
              @confirm="command.state.confirmed = $event"
              @perform="save"
            />
          </form>
          <RouterLink
            v-if="data.available && !dirty && !command.state.blocked && !command.state.uncertain"
            :to="`/resumes/${data.publicId}`"
            class="text-link"
            >查看当前游客履历页</RouterLink
          >
        </template>
        <ReviewWriteControls v-else :command="command" label="保存公开页设置" confirmation="" />
        <div v-if="data?.available && !command.state.done">
          <ElButton :aria-expanded="showSummary" @click="showSummary = !showSummary"
            >合作评价汇总设置</ElButton
          >
          <SummaryConsent v-if="showSummary" path="/me/review-summary" />
        </div>
      </section>
    </ReadState>
  </div>
</template>
