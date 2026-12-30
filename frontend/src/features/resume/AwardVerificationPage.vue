<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { awardVerificationApi } from './award-verification-api'
import { usePublicResumeEditor } from './usePublicResumeEditor'
import ReadState from '../competition/moderation/ReadState.vue'
import ReviewWriteControls from './ReviewWriteControls.vue'
import './resume.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? '')),
  selected = ref<string[]>([])
const canonical = (values: string[]) => JSON.stringify([...values].sort())
const editor = usePublicResumeEditor(
  () => awardVerificationApi.context(id.value),
  () => id.value,
  (): boolean =>
    !!editor.data.value &&
    canonical(selected.value) !==
      canonical(editor.data.value.settings.selections.map((s) => s.awardId)),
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
const missing = computed(() =>
  data.value
    ? selected.value.filter((v) => !data.value!.awards.awards.some((a) => a.awardId === v)).length
    : 0,
)
watch(data, (v) => {
  selected.value = v?.settings.selections.map((s) => s.awardId) ?? []
})
watch(
  selected,
  () => {
    command.state.confirmed = false
  },
  { deep: true },
)
const labels = {
  DISABLED: '尚未选择奖项核验摘要',
  STALE: '内容版本已变化，请重新核对逐项选择',
  AGE_RESTRICTED: '当前年龄条件不能新增授权',
  READY: '奖项选择准备完成，仍须确认发布',
  REVIEW_UNAVAILABLE: '部分所选记录当前不可用，请核对或清空选择',
}
async function perform() {
  if (disabled.value || !data.value || !command.state.confirmed) return
  const target = id.value,
    input = {
      expectedVersion: data.value.settings.version,
      expectedContentVersion: data.value.awards.version,
      awardIds: [...selected.value].sort(),
      policyVersion: 'AWARD_VERIFICATION_V1' as const,
      consentAccepted: selected.value.length > 0,
    }
  await command.run(async (key) => {
    const r = await awardVerificationApi.save(target, input, key)
    return `奖项核验设置回执已确认，第 ${r.version} 版，选择 ${r.selectedCount} 项。准备不等于发布，请重新读取并前往确认发布。`
  })
}
</script>
<template>
  <div class="page-container account-page resume-page publication-settings">
    <h1>奖项核验摘要授权</h1>
    <p>默认不选。只准备当前版本该奖项自身已通过的材料审核摘要，不套用整条经历或其他奖项的结论。</p>
    <p>
      保存替换整组选择，原发布需要重新确认；游客还必须获得公开奖项字段授权，材料及私有审核信息始终不随摘要公开。
    </p>
    <ElButton :disabled="loading || command.state.busy" @click="requestRead"
      >重新读取奖项核验选择</ElButton
    >
    <section v-if="discard" role="alert">
      <p>重新读取会放弃未保存选择和原请求恢复记录。</p>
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
          <h2>内容第 {{ data.awards.version }} 版的奖项</h2>
          <p role="status">{{ labels[data.settings.state] }}</p>
          <p v-if="!data.awards.awards.length">
            当前版本没有奖项。可清空旧选择；添加奖项后需重新读取。
          </p>
          <p v-if="missing" role="alert">
            有 {{ missing }} 项旧选择已不属于当前奖项列表，请先清空选择后重新核对。
          </p>
          <form class="resume-form" @submit.prevent="perform">
            <fieldset :disabled="disabled">
              <legend>逐项选择要公开的核验摘要</legend>
              <label
                v-for="award in data.awards.awards"
                :key="award.awardId"
                class="publication-choice"
                ><input
                  v-model="selected"
                  type="checkbox"
                  :value="award.awardId"
                />允许公开奖项核验摘要：{{ award.name }}</label
              >
              <ElButton :disabled="disabled || !selected.length" @click="selected = []"
                >清空选择</ElButton
              >
            </fieldset>
            <p>
              保存时由服务端检查当前版该奖项的准确通过记录；选择本身不会创建审核结论。清空仅撤销本项准备，不改变其他授权。
            </p>
            <ReviewWriteControls
              :command="command"
              :disabled="disabled"
              label="保存奖项核验准备"
              confirmation="我已核对逐项范围，确认替换本次奖项核验选择"
              @confirm="command.state.confirmed = $event"
              @perform="perform"
            />
          </form> </template
        ><ReviewWriteControls v-else :command="command" label="保存奖项核验准备" confirmation="" />
      </section>
    </ReadState>
    <nav class="resume-link-nav">
      <RouterLink :to="`/account/experiences/${id}/publish`" class="text-link"
        >前往确认发布</RouterLink
      ><RouterLink :to="`/account/experiences/${id}`" class="text-link">返回经历详情</RouterLink>
    </nav>
  </div>
</template>
