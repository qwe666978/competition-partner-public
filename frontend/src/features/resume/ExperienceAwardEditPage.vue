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
  awardId = computed(() => String(route.params.awardId ?? ''))
async function read() {
  return awardApi.editContext(id.value, awardId.value)
}
const { session, data, loading, error, status, capture, current, reload, retry } = usePageRead(
  read,
  { private: true, key: () => `${id.value}:${awardId.value}` },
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
const dirty = computed(
    () =>
      !!data.value &&
      JSON.stringify(normalizeAward(form.value)) !==
        JSON.stringify(normalizeAward(data.value.selected)),
  ),
  errors = computed(() => awardIssues(form.value)),
  disabled = computed(
    () =>
      busy.value ||
      loading.value ||
      !!error.value ||
      !data.value ||
      blocked.value ||
      !!saved.value ||
      !!uncertain.value ||
      data.value.view.version >= Number.MAX_SAFE_INTEGER,
  )
watch(
  [id, awardId, () => session.user?.id, () => session.authGeneration],
  () => {
    form.value = emptyAward()
    confirmed.value = busy.value = blocked.value = discard.value = false
    saved.value = uncertain.value = null
    feedback.value = ''
    keys.clear()
  },
  { flush: 'sync' },
)
watch(data, (v) => {
  if (v) {
    form.value = normalizeAward(v.selected)
    confirmed.value = false
  }
})
watch(form, () => (confirmed.value = false), { deep: true, flush: 'sync' })
async function reread() {
  if (busy.value) return
  const token = capture()
  discard.value = false
  await reload()
  if (current(token) && !error.value && data.value) {
    form.value = normalizeAward(data.value.selected)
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
    busy.value ||
    loading.value ||
    error.value ||
    blocked.value ||
    saved.value ||
    (replay
      ? !uncertain.value
      : disabled.value || !dirty.value || !confirmed.value || !!errors.value.length)
  )
    return
  const body: AwardAdd = uncertain.value ?? {
      expectedVersion: data.value.view.version,
      ...normalizeAward(form.value),
    },
    token = capture()
  busy.value = true
  feedback.value = ''
  try {
    const result = await awardApi.update(
      id.value,
      awardId.value,
      body,
      keys.forRequest('experience-award-edit', `${id.value}:${awardId.value}`, body),
      data.value.view.awards,
    )
    if (current(token)) {
      saved.value = result
      uncertain.value = null
      form.value = emptyAward()
      confirmed.value = false
      feedback.value = `奖项修改已保存，生成第 ${result.version} 版。旧版本保留。`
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
        <h1>修改私有奖项</h1>
        <p>仅自己可见 · 用户自述 · 不证明官方获奖。</p>
      </div>
      <ElButton :disabled="busy || loading" @click="requestRead">重新读取当前奖项</ElButton>
    </div>
    <section v-if="discard" class="form-card" role="alert">
      <p>重新读取会放弃本页修改和未确认请求。是否继续？</p>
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
          第 {{ saved?.version ?? data.view.version }} 版 · 仅修改当前这项自述奖项，其他奖项保留。
        </p>
        <FeedbackAlert
          :message="feedback"
          :type="saved ? 'success' : feedback.startsWith('已读取') ? 'info' : 'error'"
        />
        <AwardList
          :awards="saved ? saved.awards.filter((a) => a.awardId === awardId) : [data.selected]"
        />
        <template v-if="!saved">
          <h2 class="resume-link-heading">修改奖项内容</h2>
          <p>保存会保留其他奖项及所有旧版。清空日期会在新版本记为未填写。</p>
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
                  :disabled="!dirty || !!errors.length"
                />确认修改此奖项并保留旧版本</label
              >
              <ElButton
                type="primary"
                native-type="submit"
                :loading="busy"
                :disabled="disabled || !dirty || !confirmed || !!errors.length"
                >保存奖项修改</ElButton
              >
            </fieldset>
          </form>
        </template>
        <div v-if="uncertain">
          <p>原修改请求已冻结，不自动换键或改用新版。</p>
          <ElButton :disabled="busy || loading" @click="save(true)">重试原奖项修改</ElButton>
        </div>
        <nav class="resume-link-nav">
          <RouterLink :to="`/account/experiences/${id}/awards`" class="text-link"
            >返回当前奖项</RouterLink
          ><RouterLink :to="`/account/experiences/${id}/history`" class="text-link"
            >查看内容历史</RouterLink
          >
        </nav>
      </section>
    </ReadState>
  </div>
</template>
