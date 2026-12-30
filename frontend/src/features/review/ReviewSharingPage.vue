<script setup lang="ts">
import SummaryConsent from './SummaryConsent.vue'
const showSummary = ref(false)
import { computed, ref, watch } from 'vue'
import { useRoute, RouterLink } from 'vue-router'
import { ElButton } from 'element-plus'
import { sharingApi, sharingPolicy, type SharingBody } from './sharing-api'
import { usePublicResumeEditor } from '../resume/usePublicResumeEditor'
import ReviewWriteControls from '../resume/ReviewWriteControls.vue'
import ReadState from '../competition/moderation/ReadState.vue'
import '../resume/resume.css'
const route = useRoute(),
  team = computed(() => String(route.params.id ?? '')),
  target = computed(() => String(route.params.target ?? ''))
const allowScores = ref(false)
const editor = usePublicResumeEditor(
  () => sharingApi.settings(team.value, target.value),
  () => `${team.value}:${target.value}`,
  (): boolean =>
    !editor.command.state.done &&
    !!editor.data.value &&
    allowScores.value !== editor.data.value.allowScores,
)
const { data, session, loading, error, status, command, discard, requestRead, reread, retry } =
  editor
const locked = computed(
  () =>
    loading.value ||
    !!error.value ||
    command.state.busy ||
    command.state.uncertain ||
    command.state.blocked ||
    command.state.done,
)
watch(data, (current) => {
  if (current) allowScores.value = current.allowScores
})
watch(
  [team, target, () => session.user?.id, () => session.authGeneration],
  () => {
    allowScores.value = false
  },
  { flush: 'sync' },
)
watch(allowScores, () => {
  if (!command.state.uncertain && !command.state.busy) command.state.confirmed = false
})
async function perform() {
  if (locked.value || !data.value || !command.state.confirmed) return
  const t = team.value,
    u = target.value,
    body: SharingBody = {
      policyVersion: sharingPolicy,
      expectedVersion: data.value.version,
      allowScores: allowScores.value,
      confirmed: true,
    }
  await command.run(async (key) => {
    await sharingApi.save(t, u, body, key)
    return '本次展示授权操作回执已确认。回执不是当前状态，请重新读取当前设置核对。'
  })
}
</script>
<template>
  <div class="page-container account-page resume-page">
    <h1>五维展示授权</h1>
    <p>团队 #{{ team }} · 合作对象 #{{ target }}</p>
    <p>本授权只涉及本人给该对象的五维评分，事实说明仍仅本人可见。</p>
    <ElButton :disabled="loading || command.state.busy" @click="requestRead"
      >重新读取当前设置</ElButton
    >
    <section v-if="discard" class="form-card" role="alert">
      <p>重新读取会放弃本页选择、确认和原请求恢复记录，不会撤销服务器可能已保存的授权。</p>
      <ElButton @click="reread">确认放弃并重新读取</ElButton
      ><ElButton @click="discard = false">保留本页状态</ElButton>
    </section>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.user ? requestRead() : retry()"
    >
      <section v-if="data || command.state.done" class="form-card resume-content">
        <form v-if="data && !command.state.done" class="resume-form" @submit.prevent="perform">
          <h2>{{ data.allowScores ? '本次读取：已授权' : '本次读取：未授权' }}</h2>
          <p>设置版本 {{ data.version }}。旧评分不会自动授权，读取不会保存选择。</p>
          <p>
            授权后，只有双方均已提交或固定评价窗口已截止，才可能向该对象展示五维；不向游客或其他队友展示。
          </p>
          <p>取消授权会停止后续读取，已被看到或发出的内容无法收回。原评分不能普通编辑或撤回。</p>
          <label class="resume-confirm"
            ><input
              type="checkbox"
              v-model="allowScores"
              :disabled="locked"
            />允许向本团队该合作对象展示五维</label
          >
          <ReviewWriteControls
            :command="command"
            :disabled="locked || data.version >= Number.MAX_SAFE_INTEGER"
            label="保存展示授权"
            confirmation="我已核对对象、选择和展示范围，确认保存本次授权设置"
            @confirm="command.state.confirmed = $event"
            @perform="perform"
          />
        </form>
        <ReviewWriteControls v-else :command="command" label="保存展示授权" confirmation="" />
        <div v-if="data?.allowScores && !command.state.done">
          <ElButton :aria-expanded="showSummary" @click="showSummary = !showSummary"
            >设置是否计入公开汇总</ElButton
          >
          <SummaryConsent
            v-if="showSummary"
            author
            :path="`/me/teams/${team}/reviews/${target}/summary-consent`"
          />
        </div>
      </section>
    </ReadState>
    <nav class="resume-link-nav">
      <RouterLink :to="`/account/teams/${team}/reviews/${target}`" class="text-link"
        >返回本人评价</RouterLink
      ><RouterLink :to="`/account/teams/${team}/received-reviews/${target}`" class="text-link"
        >查看该对象给本人的五维</RouterLink
      >
    </nav>
  </div>
</template>
