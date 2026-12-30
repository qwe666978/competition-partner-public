<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { ApiError, errorMessage } from '../../api/http'
import FeedbackAlert from '../../components/FeedbackAlert.vue'
import { usePageRead } from '../competition/moderation/usePageRead'
import ReadState from '../competition/moderation/ReadState.vue'
import { actionKeys } from '../competition/moderation/actionKeys'
import { teamLinkApi } from './team-link-api'
import type { TeamLinkChange, TeamLinkView } from './team-link-model'
import TeamAssociationDetails from './TeamAssociationDetails.vue'
import './resume.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? '')),
  historical = computed(() => String(route.params.version ?? '') !== ''),
  version = computed(() => (historical.value ? Number(route.params.version) : undefined)),
  page = ref(1)
async function read() {
  if (historical.value && (!Number.isSafeInteger(version.value) || (version.value ?? 0) < 1))
    throw new ApiError(400, { code: 'INVALID_VERSION', message: '请选择有效历史版本。' })
  return teamLinkApi.context(id.value, page.value, version.value)
}
const { session, data, loading, error, status, capture, current, reload, retry } = usePageRead(
  read,
  { private: true, key: () => `${id.value}:${route.params.version ?? 'current'}:${page.value}` },
)
const choice = ref(''),
  confirmed = ref(false),
  busy = ref(false),
  blocked = ref(false),
  discard = ref(false),
  feedback = ref(''),
  saved = ref<TeamLinkView | null>(null),
  uncertain = ref<TeamLinkChange | null>(null),
  keys = actionKeys()
const disabled = computed(
  () =>
    busy.value ||
    loading.value ||
    !!error.value ||
    blocked.value ||
    !!saved.value ||
    !!uncertain.value ||
    !data.value ||
    historical.value ||
    data.value.view.version >= Number.MAX_SAFE_INTEGER,
)
const selected = computed(() =>
    data.value?.candidates?.items.find((x) => x.membershipId === choice.value),
  ),
  validChoice = computed(() =>
    choice.value === 'UNLINK'
      ? !!data.value?.view.association
      : !!selected.value &&
        selected.value.membershipId !== data.value?.view.association?.membershipId,
  )
watch(
  [id, () => route.params.version, () => session.user?.id, () => session.authGeneration],
  () => {
    page.value = 1
    choice.value = ''
    confirmed.value = busy.value = blocked.value = discard.value = false
    saved.value = uncertain.value = null
    feedback.value = ''
    keys.clear()
  },
  { flush: 'sync' },
)
watch(data, () => {
  choice.value = ''
  confirmed.value = false
})
watch(choice, () => (confirmed.value = false), { flush: 'sync' })
async function reread() {
  if (busy.value) return
  const token = capture()
  discard.value = false
  await reload()
  if (current(token) && !error.value) {
    blocked.value = false
    saved.value = uncertain.value = null
    choice.value = ''
    confirmed.value = false
    keys.clear()
    feedback.value = '已读取服务器状态，请重新核对；读取不代表上次保存成功。'
  }
}
function requestRead() {
  if (choice.value || uncertain.value) discard.value = true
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
    (replay ? !uncertain.value : disabled.value || !confirmed.value || !validChoice.value)
  )
    return
  const body =
      uncertain.value ??
      ({
        expectedVersion: data.value.view.version,
        action: choice.value === 'UNLINK' ? 'UNLINK' : 'LINK',
        membershipId: choice.value === 'UNLINK' ? null : choice.value,
      } as TeamLinkChange),
    token = capture()
  busy.value = true
  feedback.value = ''
  try {
    const result = await teamLinkApi.change(
      id.value,
      body,
      keys.forRequest('experience-team-link', id.value, body),
    )
    if (current(token)) {
      saved.value = result
      uncertain.value = null
      confirmed.value = false
      feedback.value = `团队关联已保存，生成第 ${result.version} 版。旧版本保留。`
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
      choice.value = ''
      uncertain.value = null
      keys.clear()
    } else if (code === 0 || code >= 500) {
      uncertain.value = { ...body }
      feedback.value += ' 保存结果尚未确认；只可手动重试原请求和原操作键。'
    } else if (code === 409 || code === 429) {
      uncertain.value = null
      blocked.value = true
      feedback.value += ' 当前选择已保留，请重新读取后核对。'
    }
  } finally {
    if (current(token)) busy.value = false
  }
}
function move(delta: number) {
  if (disabled.value) return
  choice.value = ''
  confirmed.value = false
  page.value += delta
}
</script>
<template>
  <div class="page-container account-page resume-page">
    <div class="breadcrumb">
      <RouterLink :to="`/account/experiences/${id}`">经历详情</RouterLink><span>/</span
      ><span>团队关联</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>{{ historical ? '历史版本团队关联' : '关联本人团队' }}</h1>
        <p>仅自己可见；关联不等于官方报名、参赛或获奖证明。</p>
      </div>
      <ElButton v-if="!historical" :disabled="busy || loading" @click="requestRead"
        >重新读取关联</ElButton
      >
    </div>
    <section v-if="discard" class="form-card" role="alert">
      <p>重新读取会放弃本页选择和未确认请求。是否继续？</p>
      <ElButton @click="reread">确认放弃并重新读取</ElButton
      ><ElButton @click="discard = false">保留本页选择</ElButton>
    </section>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.user ? requestRead() : retry()"
      ><section v-if="data" class="form-card resume-content">
        <p>
          第 {{ saved?.version ?? data.view.version }} 版 ·
          内容仍为用户自述。关联只证明本人站内成员历史。
        </p>
        <FeedbackAlert
          :message="feedback"
          :type="saved ? 'success' : feedback.startsWith('已读取') ? 'info' : 'error'"
        /><TeamAssociationDetails :association="(saved ?? data.view).association" />
        <p v-if="!historical && data.otherEvent?.association" role="status">
          当前版本已有独立赛事引用。切换前请先明确解除，旧版本会保留。<RouterLink
            :to="`/account/experiences/${id}/event-link`"
            class="text-link"
            >查看并解除独立赛事引用</RouterLink
          >
        </p>
        <template v-if="!historical && !saved && !data.otherEvent?.association"
          ><h2 class="resume-link-heading">选择成员关系</h2>
          <p>只列出本人同领域的当前或历史成员记录。选择后确认保存；翻页会清除选择。</p>
          <form @submit.prevent="save()">
            <fieldset class="resume-link-options" :disabled="disabled">
              <label
                v-for="c in data.candidates?.items ?? []"
                :key="c.membershipId"
                class="resume-link-option"
                ><input
                  v-model="choice"
                  type="radio"
                  name="membership"
                  :value="c.membershipId"
                  :disabled="c.membershipId === data.view.association?.membershipId"
                /><span
                  ><strong>{{ c.competitionTitle }}</strong
                  ><br />团队 #{{ c.teamId }} · 成员记录 #{{ c.membershipId }}<br />加入：{{
                    new Date(c.joinedAt).toLocaleString('zh-CN', { hour12: false })
                  }}
                  ·
                  {{
                    c.leftAtSnapshot ? '有离开时间记录' : '尚未记录离开时间，不代表现在仍在队'
                  }}</span
                ></label
              >
              <p v-if="!data.candidates?.items.length">
                本页没有可关联的本人同领域成员记录。未列出不代表没有参赛经历。
              </p>
              <label v-if="data.view.association" class="resume-link-option"
                ><input v-model="choice" type="radio" name="membership" value="UNLINK" /><span
                  >解除当前版本的团队关联（旧版本保留）</span
                ></label
              ><label class="resume-confirm"
                ><input
                  v-model="confirmed"
                  type="checkbox"
                  :disabled="!validChoice"
                />确认本次关联变更并保留旧版本</label
              ><ElButton
                type="primary"
                native-type="submit"
                :disabled="disabled || !validChoice || !confirmed"
                :loading="busy"
                >保存关联变更</ElButton
              >
            </fieldset>
          </form>
          <div v-if="data.candidates" class="resume-pagination">
            <ElButton :disabled="disabled || page <= 1" @click="move(-1)">上一页</ElButton
            ><span>第 {{ page }} 页</span
            ><ElButton
              :disabled="disabled || page >= 1000000 || page * 20 >= data.candidates.total"
              @click="move(1)"
              >下一页</ElButton
            >
          </div></template
        >
        <div v-if="uncertain">
          <p>原请求已冻结，不自动换键或覆盖后续版本。</p>
          <ElButton :disabled="busy || loading" @click="save(true)">重试原关联变更</ElButton>
        </div>
        <nav class="resume-link-nav">
          <RouterLink :to="`/account/experiences/${id}`" class="text-link">返回最新经历</RouterLink
          ><RouterLink :to="`/account/experiences/${id}/history`" class="text-link"
            >查看内容历史</RouterLink
          >
        </nav>
      </section></ReadState
    >
  </div>
</template>
