<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { ApiError, errorMessage } from '../../api/http'
import FeedbackAlert from '../../components/FeedbackAlert.vue'
import { usePageRead } from '../competition/moderation/usePageRead'
import ReadState from '../competition/moderation/ReadState.vue'
import { actionKeys } from '../competition/moderation/actionKeys'
import { eventLinkApi } from './event-link-api'
import type { EventChange, EventView } from './event-link-model'
import EventReferenceDetails from './EventReferenceDetails.vue'
import './resume.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? '')),
  historical = computed(() => String(route.params.version ?? '') !== ''),
  version = computed(() => (historical.value ? Number(route.params.version) : undefined)),
  page = ref(1),
  query = ref(''),
  appliedQuery = ref(''),
  searchError = ref('')
async function read() {
  if (historical.value && (!Number.isSafeInteger(version.value) || (version.value ?? 0) < 1))
    throw new ApiError(400, { code: 'INVALID_VERSION', message: '请选择有效历史版本。' })
  return eventLinkApi.context(id.value, page.value, appliedQuery.value, version.value)
}
const { session, data, loading, error, status, capture, current, reload, retry } = usePageRead(
  read,
  {
    private: true,
    key: () =>
      `${id.value}:${route.params.version ?? 'current'}:${page.value}:${appliedQuery.value}`,
  },
)
const choice = ref(''),
  confirmed = ref(false),
  busy = ref(false),
  blocked = ref(false),
  discard = ref(false),
  feedback = ref(''),
  saved = ref<EventView | null>(null),
  uncertain = ref<EventChange | null>(null),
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
    !!data.value.otherTeam?.association ||
    data.value.view.version >= Number.MAX_SAFE_INTEGER,
)
const selected = computed(() =>
    data.value?.candidates?.items.find((x) => x.scopeId === choice.value),
  ),
  validChoice = computed(() =>
    choice.value === 'UNLINK'
      ? !!data.value?.view.association
      : !!selected.value &&
        (selected.value.scopeId !== data.value?.view.association?.scopeId ||
          selected.value.competitionRevisionId !==
            data.value?.view.association?.competitionRevisionId),
  )
watch(
  [id, () => route.params.version, () => session.user?.id, () => session.authGeneration],
  () => {
    page.value = 1
    query.value = appliedQuery.value = searchError.value = ''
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
function search() {
  if (disabled.value) return
  searchError.value = ''
  if (
    [...query.value.trim()].length > 100 ||
    [...query.value].some((c) => {
      const n = c.codePointAt(0)!
      return n < 32 || (n >= 127 && n <= 159)
    })
  ) {
    searchError.value = '关键词最多100字，不能包含控制字符。'
    return
  }
  choice.value = ''
  confirmed.value = false
  if (page.value === 1 && appliedQuery.value === query.value.trim()) void reload()
  else {
    page.value = 1
    appliedQuery.value = query.value.trim()
  }
}
function move(delta: number) {
  if (disabled.value) return
  choice.value = ''
  confirmed.value = false
  page.value += delta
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
  const body: EventChange = uncertain.value ?? {
      expectedVersion: data.value.view.version,
      action: choice.value === 'UNLINK' ? 'UNLINK' : 'LINK',
      scopeId: choice.value === 'UNLINK' ? null : choice.value,
      expectedCompetitionRevisionId:
        choice.value === 'UNLINK' ? null : selected.value!.competitionRevisionId,
    },
    token = capture()
  busy.value = true
  feedback.value = ''
  try {
    const result = await eventLinkApi.change(
      id.value,
      body,
      keys.forRequest('experience-event-link', id.value, body),
    )
    if (current(token)) {
      saved.value = result
      uncertain.value = null
      confirmed.value = false
      choice.value = ''
      feedback.value = `赛事引用已保存，生成第 ${result.version} 版。旧版本保留。`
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
      feedback.value += ' 保存结果尚未确认；只可手动重试原正文和原操作键。'
    } else if (code === 409 || code === 429) {
      uncertain.value = null
      blocked.value = true
      feedback.value += ' 当前选择已保留，请重新读取后核对。'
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
      ><span>独立赛事引用</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>{{ historical ? '历史版本赛事引用' : '引用站内赛事' }}</h1>
        <p>不需要站内团队；仅记录本人自述，不证明官方报名或参赛。</p>
      </div>
      <ElButton v-if="!historical" :disabled="busy || loading" @click="requestRead"
        >重新读取赛事引用</ElButton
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
        <p>第 {{ saved?.version ?? data.view.version }} 版 · 内容仍为用户自述，引用不等于认证。</p>
        <FeedbackAlert
          :message="feedback"
          :type="saved ? 'success' : feedback.startsWith('已读取') ? 'info' : 'error'"
        /><EventReferenceDetails :association="(saved ?? data.view).association" />
        <p v-if="!historical && data.otherTeam?.association" role="status">
          当前版本已有团队成员关系关联。切换前请先明确解除，旧证明记录会保留。<RouterLink
            :to="`/account/experiences/${id}/team-link`"
            class="text-link"
            >查看并解除团队关联</RouterLink
          >
        </p>
        <template v-if="!historical && !saved && !data.otherTeam?.association"
          ><h2 class="resume-link-heading">选择已公开的赛事来源</h2>
          <p>只列出同领域的公开已审来源；截止或结束仍可引用。搜索、翻页会清除当前选择。</p>
          <form class="resume-event-search" @submit.prevent="search">
            <label for="event-reference-query"
              >按赛事标题搜索（最多100字）<input
                id="event-reference-query"
                v-model="query"
                class="native-control"
                :disabled="disabled" /></label
            ><ElButton native-type="submit" :disabled="disabled">搜索赛事来源</ElButton>
          </form>
          <FeedbackAlert :message="searchError" />
          <form @submit.prevent="save()">
            <fieldset class="resume-link-options" :disabled="disabled">
              <label
                v-for="c in data.candidates?.items ?? []"
                :key="c.scopeId"
                class="resume-link-option"
                ><input
                  v-model="choice"
                  type="radio"
                  name="event-source"
                  :value="c.scopeId"
                  :disabled="
                    c.scopeId === data.view.association?.scopeId &&
                    c.competitionRevisionId === data.view.association?.competitionRevisionId
                  "
                /><span
                  ><strong>{{ c.competitionTitle }}</strong
                  ><br />{{ c.editionName }} · {{ c.scopeName ?? '主赛道' }}<br />届次赛道 #{{
                    c.scopeId
                  }}
                  · 已选来源版本 #{{ c.competitionRevisionId }}</span
                ></label
              >
              <p v-if="!data.candidates?.items.length">
                本页没有符合条件的公开来源。可调整关键词；未列出不代表没有参赛经历。
              </p>
              <label v-if="data.view.association" class="resume-link-option"
                ><input v-model="choice" type="radio" name="event-source" value="UNLINK" /><span
                  >解除当前版本的独立赛事引用（旧版本保留）</span
                ></label
              ><label class="resume-confirm"
                ><input
                  v-model="confirmed"
                  type="checkbox"
                  :disabled="!validChoice"
                />确认本次赛事引用变更并保留旧版本</label
              ><ElButton
                type="primary"
                native-type="submit"
                :loading="busy"
                :disabled="disabled || !validChoice || !confirmed"
                >保存赛事引用变更</ElButton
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
          <p>原请求已冻结，不自动换键或改用新的赛事来源版本。</p>
          <ElButton :disabled="busy || loading" @click="save(true)">重试原赛事引用变更</ElButton>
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
