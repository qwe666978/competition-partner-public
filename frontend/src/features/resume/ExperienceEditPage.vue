<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { ApiError, errorMessage } from '../../api/http'
import FeedbackAlert from '../../components/FeedbackAlert.vue'
import { usePageRead } from '../competition/moderation/usePageRead'
import ReadState from '../competition/moderation/ReadState.vue'
import { actionKeys } from '../competition/moderation/actionKeys'
import { experienceApi } from './api'
import { emptyInput, normalized, issues, type ExperienceUpdate, type Experience } from './model'
import ExperienceFields from './ExperienceFields.vue'
import './resume.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const { session, data, loading, error, status, capture, current, reload, retry } = usePageRead(
  () => experienceApi.detail(id.value),
  { private: true, key: () => id.value },
)
const form = ref(emptyInput()),
  confirmed = ref(false),
  busy = ref(false),
  blocked = ref(false),
  discard = ref(false),
  feedback = ref(''),
  saved = ref<Experience | null>(null),
  uncertain = ref<ExperienceUpdate | null>(null),
  keys = actionKeys()
const dirty = computed(
    () =>
      !!data.value &&
      JSON.stringify(normalized(form.value)) !== JSON.stringify(normalized(data.value)),
  ),
  errors = computed(() => issues(form.value)),
  disabled = computed(
    () =>
      busy.value ||
      blocked.value ||
      loading.value ||
      !!error.value ||
      !!saved.value ||
      !!uncertain.value ||
      !data.value ||
      data.value.version >= Number.MAX_SAFE_INTEGER,
  )
watch(
  [id, () => session.user?.id, () => session.authGeneration],
  () => {
    form.value = emptyInput()
    confirmed.value = busy.value = blocked.value = discard.value = false
    saved.value = uncertain.value = null
    feedback.value = ''
    keys.clear()
  },
  { flush: 'sync' },
)
watch(data, (v) => {
  if (v) {
    form.value = normalized(v)
    confirmed.value = false
  }
})
watch(form, () => (confirmed.value = false), { deep: true, flush: 'sync' })
async function readCurrent() {
  if (busy.value) return
  const token = capture()
  discard.value = false
  await reload()
  if (!current(token)) return
  if (!error.value && data.value) {
    form.value = normalized(data.value)
    uncertain.value = saved.value = null
    blocked.value = confirmed.value = false
    keys.clear()
    feedback.value = '已读取最新版本，请重新核对；读取不代表上次保存成功。'
  }
}
function requestRead() {
  if (dirty.value || uncertain.value) discard.value = true
  else void readCurrent()
}
async function save(replay = false) {
  if (
    !session.user ||
    !data.value ||
    busy.value ||
    loading.value ||
    error.value ||
    blocked.value ||
    saved.value ||
    (replay
      ? !uncertain.value
      : disabled.value || !dirty.value || !confirmed.value || errors.value.length)
  )
    return
  const body = uncertain.value ?? {
      expectedVersion: data.value.version,
      content: normalized(form.value),
    },
    token = capture()
  busy.value = true
  feedback.value = ''
  try {
    const result = await experienceApi.update(
      id.value,
      body,
      keys.forRequest('experience-update', id.value, body),
    )
    if (current(token)) {
      saved.value = result
      uncertain.value = null
      confirmed.value = false
      feedback.value = `修改已保存，生成第 ${result.version} 版。旧版本保留。`
    }
  } catch (cause) {
    if (!current(token)) return
    feedback.value = errorMessage(cause)
    confirmed.value = false
    const code = cause instanceof ApiError ? cause.status : 0
    if ([401, 403, 404].includes(code)) {
      status.value = code
      error.value = feedback.value
      data.value = null
      form.value = emptyInput()
      uncertain.value = null
      keys.clear()
    } else if (code === 0 || code >= 500) {
      uncertain.value = { expectedVersion: body.expectedVersion, content: { ...body.content } }
      feedback.value += ' 保存结果尚未确认；只可手动重试原正文和原操作键。'
    } else if (code === 409 || code === 429) {
      blocked.value = true
      uncertain.value = null
      feedback.value += ' 当前输入已保留，请重新读取后核对。'
    }
  } finally {
    if (current(token)) busy.value = false
  }
}
</script>
<template>
  <div class="page-container account-page resume-page">
    <div class="breadcrumb">
      <RouterLink :to="`/account/experiences/${id}`">经历详情</RouterLink><span>/</span
      ><span>修改私有经历</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>修改私有经历</h1>
        <p>每次保存生成新版本，旧内容保留，全部仍仅自己可见。</p>
      </div>
      <ElButton :disabled="busy || loading" @click="requestRead">重新读取最新版本</ElButton>
    </div>
    <section v-if="discard" class="form-card" role="alert">
      <p>重新读取会放弃本页未保存的输入和未确认请求。请先核对是否需要保留。</p>
      <ElButton @click="readCurrent">确认放弃并重新读取</ElButton
      ><ElButton @click="discard = false">保留本页输入</ElButton>
    </section>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.user ? requestRead() : retry()"
    >
      <section v-if="data" class="form-card resume-content">
        <p>
          读取时版本：{{ data.version }} · 用户自述 ·
          未核验。修改不会新增一条经历，也不会成为官方参赛或获奖证明。
        </p>
        <FeedbackAlert :message="feedback" :type="saved ? 'success' : 'error'" />
        <p v-if="data.version >= Number.MAX_SAFE_INTEGER">版本已达上限，暂不能继续修改。</p>
        <template v-if="saved"
          ><RouterLink :to="`/account/experiences/${id}`" class="button-link primary"
            >查看最新经历</RouterLink
          ><RouterLink :to="`/account/experiences/${id}/history`" class="resume-back text-link"
            >查看历史版本</RouterLink
          ></template
        >
        <form v-else class="resume-form" @submit.prevent="save()">
          <fieldset :disabled="disabled">
            <ExperienceFields v-model="form" />
            <ul v-if="errors.length" role="alert">
              <li v-for="e in errors" :key="e">{{ e }}</li>
            </ul>
            <label class="resume-confirm"
              ><input
                v-model="confirmed"
                type="checkbox"
                :disabled="!dirty || !!errors.length"
              />确认本次修改并保留旧版本</label
            ><ElButton
              type="primary"
              native-type="submit"
              :loading="busy"
              :disabled="disabled || !dirty || !confirmed || !!errors.length"
              >保存修改</ElButton
            >
          </fieldset>
        </form>
        <div v-if="uncertain">
          <p>原请求已冻结；重试不会换键或覆盖之后的新版本。</p>
          <ElButton :disabled="busy || loading" @click="save(true)">重试原修改</ElButton>
        </div>
      </section>
    </ReadState>
  </div>
</template>
