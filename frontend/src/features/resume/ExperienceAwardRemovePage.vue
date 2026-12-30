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
import { type AwardView } from './award-model'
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
const confirmed = ref(false),
  busy = ref(false),
  blocked = ref(false),
  discard = ref(false),
  feedback = ref(''),
  saved = ref<AwardView | null>(null),
  uncertain = ref<{ expectedVersion: number } | null>(null),
  keys = actionKeys()
const disabled = computed(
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
    confirmed.value = busy.value = blocked.value = discard.value = false
    saved.value = uncertain.value = null
    feedback.value = ''
    keys.clear()
  },
  { flush: 'sync' },
)
watch(data, (v) => {
  if (v) {
    confirmed.value = false
  }
})
async function reread() {
  if (busy.value) return
  const token = capture()
  discard.value = false
  await reload()
  if (current(token) && !error.value && data.value) {
    saved.value = uncertain.value = null
    blocked.value = confirmed.value = false
    keys.clear()
    feedback.value = '已读取服务器状态，请重新核对；读取不代表上次移除成功。'
  }
}
function requestRead() {
  if (confirmed.value || uncertain.value || blocked.value) discard.value = true
  else void reread()
}
async function remove(replay = false) {
  if (
    !data.value ||
    !session.user ||
    busy.value ||
    loading.value ||
    error.value ||
    blocked.value ||
    saved.value ||
    (replay ? !uncertain.value : disabled.value || !confirmed.value)
  )
    return
  const body = uncertain.value ?? { expectedVersion: data.value.view.version },
    token = capture()
  busy.value = true
  feedback.value = ''
  try {
    const result = await awardApi.remove(
      id.value,
      awardId.value,
      body,
      keys.forRequest('experience-award-remove', `${id.value}:${awardId.value}`, body),
      data.value.view.awards,
    )
    if (current(token)) {
      saved.value = result
      uncertain.value = null
      confirmed.value = false
      feedback.value = `已从第 ${result.version} 版移除该奖项。旧私有历史保留。`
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
      uncertain.value = null
      keys.clear()
    } else if (code === 0 || code >= 500) {
      uncertain.value = { ...body }
      feedback.value += ' 移除结果尚未确认；只可手动重试原目标、正文和操作键。'
    } else if (code === 409 || code === 429) {
      blocked.value = true
      uncertain.value = null
      feedback.value += ' 请重新读取移除目标后核对。'
    }
  } finally {
    if (current(token)) busy.value = false
  }
}
</script>
<template>
  <div class="page-container account-page resume-page">
    <div class="breadcrumb">
      <RouterLink :to="`/account/experiences/${id}/awards`">私有奖项</RouterLink><span>/</span
      ><span>移除确认</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>从新版本移除奖项</h1>
        <p>仅自己可见 · 旧历史保留 · 不物理清除记录。</p>
      </div>
      <ElButton v-if="!saved" :disabled="busy || loading" @click="requestRead"
        >重新读取移除目标</ElButton
      >
    </div>
    <section v-if="discard" class="form-card" role="alert">
      <p>重新读取会放弃本页确认和未确认请求。是否继续？</p>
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
      <section v-if="data" class="form-card resume-content">
        <p>
          第 {{ saved?.version ?? data.view.version }} 版 ·
          {{ saved ? saved.awards.length : data.view.awards.length }} 项自述奖项。
        </p>
        <FeedbackAlert
          :message="feedback"
          :type="saved ? 'success' : feedback.startsWith('已读取') ? 'info' : 'error'"
        />
        <template v-if="!saved">
          <AwardList :awards="[data.selected]" />
          <h2 class="resume-link-heading">请确认移除范围</h2>
          <p>确认后生成新经历版本，仅新版不再包含这项奖项。其他奖项、经历正文和站内关联保留。</p>
          <p>旧私有历史仍可由本人查看。这不是物理删除、账号注销或隐私清除。</p>
          <p>旧成功请求只返回当时回执，不会恢复当前奖项。之后重新新增会使用新编号。</p>
          <form class="resume-form" @submit.prevent="remove()">
            <fieldset :disabled="disabled">
              <label class="resume-confirm"
                ><input
                  v-model="confirmed"
                  type="checkbox"
                />我确认仅从新版本移除，旧历史仍保留</label
              >
              <ElButton
                type="danger"
                native-type="submit"
                :loading="busy"
                :disabled="disabled || !confirmed"
                >确认移除此奖项</ElButton
              >
            </fieldset>
          </form>
        </template>
        <RouterLink
          v-else
          :to="`/account/experiences/${id}/history/${data.view.version}/awards`"
          class="text-link"
          >查看移除前的历史奖项</RouterLink
        >
        <div v-if="uncertain">
          <p>原移除请求已冻结，不自动换键或改用新版。</p>
          <ElButton :disabled="busy || loading" @click="remove(true)">重试原奖项移除</ElButton>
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
