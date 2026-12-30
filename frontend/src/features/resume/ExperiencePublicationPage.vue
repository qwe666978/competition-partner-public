<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { usePageRead } from '../competition/moderation/usePageRead'
import ReadState from '../competition/moderation/ReadState.vue'
import {
  publicationApi,
  publicationFields,
  type PublicationField,
  type PublicationInput,
} from './publication-api'
import { domains } from './model'
import { useReviewWrite } from './useReviewWrite'
import ReviewWriteControls from './ReviewWriteControls.vue'
import './resume.css'

const route = useRoute()
const id = computed(() => String(route.params.id ?? ''))
const { session, data, loading, error, status, capture, current, reload, retry } = usePageRead(
  () => publicationApi.context(id.value),
  { private: true, key: () => id.value },
)
const enabled = ref(false),
  selected = ref<PublicationField[]>([]),
  discard = ref(false)
const command = useReviewWrite(
  () => `${id.value}:${session.user?.id}:${session.authGeneration}`,
  (code, message) => {
    status.value = code
    error.value = message
    data.value = null
  },
)
const ordered = computed(() =>
  (Object.keys(publicationFields) as PublicationField[]).filter((f) => selected.value.includes(f)),
)
const dirty = computed(
  () =>
    !!data.value &&
    (enabled.value !== data.value.settings.enabled ||
      JSON.stringify(ordered.value) !== JSON.stringify(data.value.settings.fields)),
)
const disabled = computed(
  () =>
    !data.value ||
    !!error.value ||
    loading.value ||
    session.loading ||
    command.state.busy ||
    command.state.blocked ||
    command.state.uncertain ||
    command.state.done ||
    data.value.settings.version >= Number.MAX_SAFE_INTEGER,
)
const labels = {
  DISABLED: '未准备公开授权',
  STALE: '内容已更新，需要重新确认',
  AGE_RESTRICTED: '当前账号不能开启公开授权',
  PREPARED: '当前版本设置已准备',
}
watch(data, (value) => {
  enabled.value = value?.settings.enabled ?? false
  selected.value = [...(value?.settings.fields ?? [])]
  command.state.confirmed = false
})
watch([enabled, () => selected.value.join(',')], () => {
  command.state.confirmed = false
})
watch(
  () => command.state.done,
  (done) => {
    if (done) data.value = null
  },
)
watch(
  [id, () => session.user?.id, () => session.authGeneration],
  () => {
    enabled.value = false
    selected.value = []
    discard.value = false
  },
  { flush: 'sync' },
)

async function reread() {
  if (command.state.busy || loading.value) return
  discard.value = false
  const token = capture()
  data.value = null
  await reload()
  if (current(token) && !error.value && data.value) command.reset()
}
function requestRead() {
  if (dirty.value || command.state.uncertain || command.state.confirmed) discard.value = true
  else void reread()
}
async function save() {
  if (disabled.value || !command.state.confirmed || !data.value || !session.user) return
  const target = id.value,
    token = capture()
  const input: PublicationInput = {
    expectedVersion: data.value.settings.version,
    expectedContentVersion: data.value.currentVersion,
    enabled: enabled.value,
    fields: [...ordered.value],
    policyVersion: 'RESUME_PUBLICATION_V1',
    consentAccepted: enabled.value,
  }
  await command.run(async (key) => {
    const receipt = await publicationApi.save(target, input, key)
    return `第 ${receipt.contentVersion} 版设置的保存回执已确认。此操作不自动发布，请重新读取并在真实发布页核对公开状态。`
  })
  if (current(token) && command.state.done) data.value = null
}
</script>
<template>
  <div class="page-container account-page resume-page">
    <div class="breadcrumb">
      <RouterLink :to="`/account/experiences/${id}`">经历详情</RouterLink><span>/</span
      ><span>发布设置与私有预览</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>发布设置与私有预览</h1>
        <p>这是本人字段准备与私有预览，保存不自动发布。真实公开状态请在发布页核对。</p>
      </div>
      <ElButton :disabled="command.state.busy || loading" @click="requestRead"
        >重新读取设置与预览</ElButton
      >
    </div>
    <section v-if="discard" class="form-card" role="alert">
      <p>重新读取会放弃本页选择和原请求重试记录，不会撤销服务器可能已保存的设置。是否继续？</p>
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
      <section
        v-if="data || command.state.done"
        class="form-card resume-content publication-settings"
      >
        <template v-if="data && !command.state.done">
          <h2 class="resume-title">{{ data.title }}</h2>
          <p>
            本页读取的内容第 {{ data.currentVersion }} 版 ·
            {{ command.state.blocked ? '服务器状态需要重新核对' : labels[data.settings.state] }}
          </p>
          <p v-if="data.settings.state === 'STALE'" role="status">
            原设置绑定第
            {{ data.settings.contentVersion }}
            版，现已暂停；不会继续预览旧内容，也不会自动采用新版。请核对后重新确认。
          </p>
          <p v-if="data.settings.state === 'AGE_RESTRICTED'" role="status">
            仅有效成年账号可开启。你仍可取消下方准备授权并确认关闭。
          </p>
          <form class="resume-form" @submit.prevent="save">
            <fieldset :disabled="disabled">
              <legend>选择此版本的字段</legend>
              <p>标题和竞赛领域为必需项。以下可选项默认关闭。</p>
              <label class="publication-choice"
                ><input
                  v-model="enabled"
                  type="checkbox"
                />准备此版本的公开授权（当前仅本人预览）</label
              >
              <div class="publication-fields">
                <label
                  v-for="(label, field) in publicationFields"
                  :key="field"
                  class="publication-choice"
                  ><input v-model="selected" type="checkbox" :value="field" />{{ label }}</label
                >
              </div>
            </fieldset>
            <p>
              内容、奖项或关联生成新版后，需要重新确认。材料、审核说明、联系方式及站内关联不会随此设置展示，其他授权不受影响。
            </p>
            <ReviewWriteControls
              :command="command"
              :disabled="disabled"
              label="保存本版设置"
              confirmation="我已核对此版本和字段，确认保存本次选择"
              @confirm="command.state.confirmed = $event"
              @perform="save"
            />
          </form>
          <section class="publication-preview" aria-labelledby="publication-preview-heading">
            <h2 id="publication-preview-heading">服务器确认的私有预览</h2>
            <p v-if="dirty">选择有未保存的修改。保存并重新读取后，才显示服务器确认的预览。</p>
            <p v-else-if="command.state.blocked || command.state.uncertain">
              保存结果或服务器状态需要核对，暂不展示之前的预览。请处理原请求或重新读取。
            </p>
            <p v-else-if="!data.content">
              暂无有效预览。开启准备授权并明确确认当前版本后，可以在这里核对所选内容。
            </p>
            <template v-else>
              <h3 class="resume-title">{{ data.content.title }}</h3>
              <p>
                {{ domains[data.content.categoryCode as keyof typeof domains] }} ·
                用户自述，不代表官方参赛或获奖证明
              </p>
              <dl class="resume-details">
                <template v-if="data.settings.fields.includes('ROLE')"
                  ><dt>角色</dt>
                  <dd class="resume-text">{{ data.content.roleText || '未填写' }}</dd></template
                >
                <template v-if="data.settings.fields.includes('RESULT')"
                  ><dt>成果</dt>
                  <dd class="resume-text">{{ data.content.resultText || '未填写' }}</dd></template
                >
                <template v-if="data.settings.fields.includes('START_DATE')"
                  ><dt>开始日期</dt>
                  <dd>{{ data.content.startDate ?? '未填写' }}</dd></template
                >
                <template v-if="data.settings.fields.includes('END_DATE')"
                  ><dt>结束日期</dt>
                  <dd>{{ data.content.endDate ?? '未填写' }}</dd></template
                >
              </dl>
              <template v-if="data.settings.fields.includes('AWARDS')"
                ><h3 class="resume-link-heading">自述奖项</h3>
                <p v-if="!data.content.awards.length">此版本没有自述奖项。</p>
                <ul v-else class="publication-awards">
                  <li v-for="(award, index) in data.content.awards" :key="index">
                    <strong>{{ award.name }}</strong>
                    <p>
                      {{ award.levelText || '未填写级别' }} · {{ award.awardedOn ?? '未填写日期' }}
                    </p>
                  </li>
                </ul></template
              >
            </template>
          </section>
        </template>
        <ReviewWriteControls
          v-if="command.state.done"
          :command="command"
          label="保存本版设置"
          confirmation=""
        />
        <p v-if="command.state.uncertain">原保存请求已冻结，不会自动改用新版或更换操作键。</p>
        <RouterLink :to="`/account/experiences/${id}`" class="text-link">返回经历详情</RouterLink>
      </section>
    </ReadState>
  </div>
</template>
