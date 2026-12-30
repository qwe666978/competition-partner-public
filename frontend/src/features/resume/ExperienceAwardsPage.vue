<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { ApiError, errorMessage } from '../../api/http'
import FeedbackAlert from '../../components/FeedbackAlert.vue'
import { usePageRead } from '../competition/moderation/usePageRead'
import ReadState from '../competition/moderation/ReadState.vue'
import { actionKeys } from '../competition/moderation/actionKeys'
import { awardApi } from './award-api'
import {
  emptyAward,
  normalizeAward,
  awardIssues,
  type AwardAdd,
  type AwardView,
} from './award-model'
import AwardList from './AwardList.vue'
import './resume.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? '')),
  historical = computed(() => String(route.params.version ?? '') !== ''),
  version = computed(() => (historical.value ? Number(route.params.version) : undefined))
async function read() {
  if (historical.value && (!Number.isSafeInteger(version.value) || (version.value ?? 0) < 1))
    throw new ApiError(400, { code: 'INVALID_VERSION', message: '请选择有效历史版本。' })
  return awardApi.context(id.value, version.value)
}
const { session, data, loading, error, status, capture, current, reload, retry } = usePageRead(
  read,
  { private: true, key: () => `${id.value}:${route.params.version ?? 'current'}` },
)
const form = ref(emptyAward()),
  confirmed = ref(false),
  busy = ref(false),
  blocked = ref(false),
  discard = ref(false),
  feedback = ref(''),
  saved = ref<AwardView | null>(null),
  uncertain = ref<AwardAdd | null>(null),
  keys = actionKeys()
const dirty = computed(() => !!form.value.name || !!form.value.levelText || !!form.value.awardedOn),
  errors = computed(() => awardIssues(form.value)),
  disabled = computed(
    () =>
      busy.value ||
      loading.value ||
      !!error.value ||
      !data.value ||
      historical.value ||
      blocked.value ||
      !!saved.value ||
      !!uncertain.value ||
      data.value.version >= Number.MAX_SAFE_INTEGER,
  )
watch(
  [id, () => route.params.version, () => session.user?.id, () => session.authGeneration],
  () => {
    form.value = emptyAward()
    confirmed.value = busy.value = blocked.value = discard.value = false
    saved.value = uncertain.value = null
    feedback.value = ''
    keys.clear()
  },
  { flush: 'sync' },
)
watch(form, () => (confirmed.value = false), { deep: true, flush: 'sync' })
async function reread() {
  if (busy.value) return
  const token = capture()
  discard.value = false
  await reload()
  if (current(token) && !error.value && data.value) {
    form.value = emptyAward()
    saved.value = uncertain.value = null
    blocked.value = confirmed.value = false
    keys.clear()
    feedback.value = '已读取服务器状态，请重新核对；读取不代表上次保存成功。'
  }
}
function requestRead() {
  if (dirty.value || uncertain.value) discard.value = true
  else void reread()
}
async function save(replay = false) {
  if (
    !data.value ||
    !session.user ||
    historical.value ||
    busy.value ||
    loading.value ||
    error.value ||
    blocked.value ||
    saved.value ||
    (replay ? !uncertain.value : disabled.value || !confirmed.value || !!errors.value.length)
  )
    return
  const body: AwardAdd = uncertain.value ?? {
      expectedVersion: data.value.version,
      ...normalizeAward(form.value),
    },
    token = capture()
  busy.value = true
  feedback.value = ''
  try {
    const result = await awardApi.add(
      id.value,
      body,
      keys.forRequest('experience-award-add', id.value, body),
      data.value.awards,
    )
    if (current(token)) {
      saved.value = result
      uncertain.value = null
      form.value = emptyAward()
      confirmed.value = false
      feedback.value = `奖项已保存，生成第 ${result.version} 版。旧版本保留。`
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
      form.value = emptyAward()
      uncertain.value = null
      keys.clear()
    } else if (code === 0 || code >= 500) {
      uncertain.value = { ...body }
      feedback.value += ' 保存结果尚未确认；只可手动重试原正文和原操作键。'
    } else if (code === 409 || code === 429) {
      blocked.value = true
      feedback.value += ' 本页输入已保留，请重新读取后核对。'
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
      ><span>私有奖项</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>{{ historical ? '历史版本奖项' : '我的私有奖项' }}</h1>
        <p>仅自己可见 · 用户自述 · 不证明官方获奖。</p>
      </div>
      <ElButton v-if="!historical" :disabled="busy || loading" @click="requestRead"
        >重新读取奖项</ElButton
      >
    </div>
    <section v-if="discard" class="form-card" role="alert">
      <p>重新读取会放弃本页输入和未确认请求。是否继续？</p>
      <ElButton @click="reread">确认放弃并重新读取</ElButton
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
          第 {{ saved?.version ?? data.version }} 版 ·
          {{ (saved ?? data).awards.length }} 项自述奖项。版本数不是获奖次数。
        </p>
        <FeedbackAlert
          :message="feedback"
          :type="saved ? 'success' : feedback.startsWith('已读取') ? 'info' : 'error'"
        />
        <AwardList
          :awards="(saved ?? data).awards"
          :edit-base="historical ? undefined : `/account/experiences/${id}/awards`"
        />
        <template v-if="!historical && !saved">
          <h2 class="resume-link-heading">新增一项奖项</h2>
          <p>
            保存会生成新版本并保留已有奖项。可从列表修改或从新版本移除奖项，旧历史保留；可从经历详情按指定版本上传私有材料，并针对本版具体奖项单独申请核验。
          </p>
          <form class="resume-form" @submit.prevent="save()">
            <fieldset :disabled="disabled">
              <label for="award-name"
                >奖项名称（必填，最多100字）<input
                  id="award-name"
                  v-model="form.name"
                  class="native-control"
                  required
              /></label>
              <label for="award-level"
                >等级说明（可选，最多100字）<input
                  id="award-level"
                  v-model="form.levelText"
                  class="native-control"
                /><span>按实际情况填写，不选择或推断官方等级。</span></label
              >
              <label for="award-date"
                >获奖日期（可选）<input
                  id="award-date"
                  v-model="form.awardedOn"
                  class="native-control"
                  type="date"
                  min="1000-01-01"
                  max="9999-12-31"
              /></label>
              <FeedbackAlert v-if="dirty && errors.length" :message="errors.join(' ')" />
              <label class="resume-confirm"
                ><input
                  v-model="confirmed"
                  type="checkbox"
                  :disabled="!!errors.length"
                />确认新增自述奖项并保留旧版本</label
              >
              <ElButton
                type="primary"
                native-type="submit"
                :loading="busy"
                :disabled="disabled || !confirmed || !!errors.length"
                >保存自述奖项</ElButton
              >
            </fieldset>
          </form>
        </template>
        <div v-if="uncertain">
          <p>原请求已冻结，不自动换键或再次新增奖项。</p>
          <ElButton :disabled="busy || loading" @click="save(true)">重试原奖项新增</ElButton>
        </div>
        <nav class="resume-link-nav">
          <RouterLink :to="`/account/experiences/${id}`" class="text-link">返回最新经历</RouterLink
          ><RouterLink :to="`/account/experiences/${id}/history`" class="text-link"
            >查看内容历史</RouterLink
          >
        </nav>
      </section>
    </ReadState>
  </div>
</template>
