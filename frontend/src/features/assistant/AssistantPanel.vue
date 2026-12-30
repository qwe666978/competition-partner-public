<script setup lang="ts">
import { esportsEnabled } from '../release/features'
import { computed, inject, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { RouterLink, routeLocationKey } from 'vue-router'
import { ElDrawer } from 'element-plus'
import { useSessionStore } from '../../stores/session'
import { ApiError, errorMessage } from '../../api/http'
import { assistantApi, type AssistantStatus, type Source, type Turn } from './api'
import AssistantMark from './AssistantMark.vue'
import { localActions, type AssistantPreview } from './context'

const session = useSessionStore()
const route = inject(routeLocationKey, undefined)
const open = ref(false)
const closing = ref(false)
const status = ref<AssistantStatus>()
const statusLoading = ref(false)
const statusError = ref('')
const denied = ref(false)
const budgetRejected = ref('')
const retryQuestion = ref('')
const busy = ref(false)
const question = ref('')
const confirmed = ref(false)
const preview = ref<AssistantPreview>()
const imported = ref(false)
const error = ref('')
const turns = ref<Turn[]>([])
const sources = ref<Source[]>([])
const pendingQuestion = ref('')
const messageArea = ref<HTMLElement>()
const composing = ref(false)
const exhausted = computed(() => status.value?.configured && status.value.remainingMicros <= 0)
const serviceLabel = computed(() => {
  if (!session.user) return '登录后使用'
  if (statusLoading.value) return '正在核对状态'
  if (denied.value) return '暂不可用'
  if (statusError.value) return '状态读取失败'
  if (exhausted.value) return '今日额度已用完'
  return status.value?.configured ? '网站操作助手' : '暂未启用'
})
// 只在浏览器内选择示例文案，不把当前网址、页面内容或个人资料传给模型。
const examples = computed(() => {
  const path = route?.path ?? ''
  if (path.startsWith('/account/experiences') || path.startsWith('/account/resume-publication'))
    return [
      '履历怎么公开？',
      '修改经历后要重新发布吗？',
      '怎么给奖项提交证明材料？',
      '帮我拟一段参赛经历，请先问我的角色、行动和成果，不编造细节。',
    ]
  if (path.startsWith('/account/matching-setup'))
    return [
      '为什么填好资料还要授权？',
      '不展示摘要能收到自己的推荐吗？',
      '队长能看到我的哪些资料？',
    ]
  if (path.includes('recommendation') || path.includes('matching'))
    return ['怎么看岗位推荐理由？', '怎么填写合作资料？', '匹配分数代表报名资格吗？']
  if (path.includes('review') || path.includes('team-memberships'))
    return ['怎么评价合作过的队友？', '如何查看收到的评价？', '怎么对评价提出申诉？']
  if (path.startsWith('/competitions'))
    return ['怎么找到官方报名地址？', '怎么收藏比赛？', '站内组队后还需要报名吗？']
  if (path.startsWith('/account/teams') || path.startsWith('/teams'))
    return [
      '怎么发布招募？',
      '帮我拟一份招募文案，请先问岗位、人数、合作方式与时间，不编造条件。',
      '如何邀请队友？',
    ]
  return ['怎么发布招募？', '履历怎么公开？', '怎么填写合作资料？']
})
watch([() => turns.value.length, pendingQuestion, busy], async () => {
  await nextTick()
  if (messageArea.value)
    messageArea.value.scrollTop =
      turns.value.length || pendingQuestion.value ? messageArea.value.scrollHeight : 0
})
let generation = 0
let controller: AbortController | undefined
let statusController: AbortController | undefined
let attemptedKey: string | undefined
let attemptedPayload = ''
const allowedPaths = new Set([
  '/competitions',
  '/teams',
  '/account/teams',
  '/account/recommendations',
  '/account/team-memberships',
  '/account/reviews',
  '/account/resume-publication',
  '/account/matching-profile',
  '/account/matching-setup',
  '/account/matching-setup?area=sports',
  '/account/recommendations?categoryCode=SPORTS',
  '/account/personal-location',
  '/account/personal-cooperation',
  '/account/competition-favorites',
  '/account/experiences',
  '/account',
  '/notifications',
  '/account/reports',
  '/account/reminders',
  '/account/security',
  '/account/security/recovery',
])
// 连同查询参数精确匹配，避免放行未知领域和额外跳转参数。
const esportsPaths = new Set([
  '/account/game-profile',
  '/account/matching-setup?area=esports',
  '/account/recommendations?categoryCode=ESPORTS',
])
const canSend = computed(
  () =>
    !!session.user &&
    !preview.value &&
    status.value?.eligible &&
    status.value.configured &&
    status.value.remainingMicros > 0 &&
    budgetRejected.value !== question.value.trim() &&
    confirmed.value &&
    !busy.value &&
    !statusLoading.value &&
    question.value.trim().length > 0,
)

function reset() {
  generation++
  controller?.abort()
  statusController?.abort()
  statusError.value = ''
  denied.value = false
  budgetRejected.value = ''
  retryQuestion.value = ''
  turns.value = []
  sources.value = []
  question.value = ''
  confirmed.value = false
  preview.value = undefined
  imported.value = false
  status.value = undefined
  error.value = ''
  busy.value = false
  statusLoading.value = false
  attemptedKey = undefined
  attemptedPayload = ''
  pendingQuestion.value = ''
  composing.value = false
}
watch([() => session.user?.id, () => session.authGeneration], () => {
  reset()
  if (open.value) void refreshStatus()
})
onBeforeUnmount(reset)

// A card opens a local preview only. The ordinary send path is the sole model call.
async function explain(value: AssistantPreview) {
  if (!session.user || closing.value || busy.value) return
  preview.value = value
  confirmed.value = false
  open.value = true
  void refreshStatus()
  await nextTick()
  if (messageArea.value) messageArea.value.scrollTop = 0
}
defineExpose({ explain })
function importDraft() {
  if (busy.value || !preview.value || !status.value?.eligible || !status.value.configured) return
  const draft = preview.value.draft
  clear()
  question.value = draft
  imported.value = true
}
watch(
  () => route?.fullPath,
  () => {
    preview.value = undefined
    if (imported.value && !busy.value) clear()
  },
)

async function show() {
  if (closing.value) return
  if (open.value) {
    open.value = false
    return
  }
  open.value = true
  await refreshStatus()
}
async function refreshStatus() {
  if (!session.user) return
  statusController?.abort()
  const request = new AbortController()
  statusController = request
  const identity = session.user.id,
    auth = session.authGeneration,
    ticket = generation
  const current = () =>
    !request.signal.aborted &&
    ticket === generation &&
    session.user?.id === identity &&
    session.authGeneration === auth
  status.value = undefined
  statusLoading.value = true
  statusError.value = ''
  denied.value = false
  try {
    const value = await assistantApi.status(request.signal)
    if (!current()) return
    if (
      typeof value.eligible !== 'boolean' ||
      typeof value.configured !== 'boolean' ||
      !Number.isSafeInteger(value.remainingMicros) ||
      value.remainingMicros < 0
    )
      throw new Error()
    status.value = value
    denied.value = !value.eligible
  } catch (cause) {
    if (!current()) return
    denied.value = cause instanceof ApiError && cause.details.code === 'ASSISTANT_ADULT_REQUIRED'
    statusError.value = errorMessage(cause).replace(/DeepSeek/gi, 'AI 服务')
    if (cause instanceof ApiError && cause.status === 401) session.clearIfCurrent(identity, auth)
  } finally {
    if (current()) statusLoading.value = false
  }
}

function checkAgain() {
  budgetRejected.value = ''
  void refreshStatus()
}

async function send() {
  if (!canSend.value || !session.user) return
  const identity = session.user.id,
    auth = session.authGeneration,
    ticket = generation
  const text = question.value.trim()
  busy.value = true
  retryQuestion.value = ''
  budgetRejected.value = ''
  pendingQuestion.value = text
  question.value = ''
  error.value = ''
  controller = new AbortController()
  const history = turns.value.slice(-12)
  const payload = JSON.stringify({ text, history })
  // A lost response must not turn a second click into another paid request.
  if (payload !== attemptedPayload || !attemptedKey) {
    attemptedKey = crypto.randomUUID()
    attemptedPayload = payload
  }
  try {
    // Only completed pairs from this panel become recent history.
    const reply = await assistantApi.ask(text, history, attemptedKey, controller.signal)
    if (ticket !== generation || session.user?.id !== identity || session.authGeneration !== auth)
      return
    turns.value.push({ role: 'user', content: text }, { role: 'assistant', content: reply.text })
    imported.value = false
    pendingQuestion.value = ''
    sources.value = reply.sources.filter(
      (source) =>
        allowedPaths.has(source.path) || (esportsEnabled.value && esportsPaths.has(source.path)),
    )
    question.value = ''
    attemptedKey = undefined
    attemptedPayload = ''
    status.value = undefined
    await refreshStatus()
  } catch (cause) {
    if (ticket !== generation || session.user?.id !== identity || session.authGeneration !== auth)
      return
    question.value = text
    const code = cause instanceof ApiError ? cause.details.code : 'NETWORK_ERROR'
    if (code === 'ASSISTANT_BUDGET') {
      budgetRejected.value = text
      await refreshStatus()
    } else if (code === 'ASSISTANT_NOT_CONFIGURED' || code === 'ASSISTANT_ADULT_REQUIRED') {
      await refreshStatus()
    } else {
      error.value = errorMessage(cause).replace(/DeepSeek/gi, 'AI 服务')
      if (
        ['ASSISTANT_ALREADY_SENT', 'ASSISTANT_PROVIDER_UNAVAILABLE', 'NETWORK_ERROR'].includes(code)
      ) {
        retryQuestion.value = text
        await refreshStatus()
      }
    }
    if (cause instanceof ApiError && cause.status === 401) session.clearIfCurrent(identity, auth)
  } finally {
    if (ticket === generation) {
      busy.value = false
      pendingQuestion.value = ''
    }
  }
}
function clear() {
  if (busy.value) return
  preview.value = undefined
  imported.value = false
  confirmed.value = false
  turns.value = []
  sources.value = []
  question.value = ''
  error.value = ''
  retryQuestion.value = ''
  budgetRejected.value = ''
  attemptedKey = undefined
  attemptedPayload = ''
}
function askAgain() {
  if (!canSend.value || question.value.trim() !== retryQuestion.value) return
  attemptedKey = undefined
  attemptedPayload = ''
  void send()
}
function onQuestionKeydown(event: KeyboardEvent) {
  // Enter confirms Chinese input while composing; it must never send that draft.
  if (
    event.key === 'Enter' &&
    !event.shiftKey &&
    !event.ctrlKey &&
    !event.metaKey &&
    !event.altKey &&
    !event.isComposing &&
    !composing.value
  ) {
    event.preventDefault()
    void send()
  }
}
</script>

<template>
  <button
    class="assistant-launcher"
    title="小助手"
    type="button"
    aria-haspopup="dialog"
    :aria-expanded="open"
    :disabled="closing"
    @click="show"
  >
    <AssistantMark /><span>小助手</span>
  </button>
  <ElDrawer
    v-model="open"
    title="竞赛搭子小助手"
    class="assistant-drawer"
    :class="{ 'assistant-guest': !session.user }"
    size="460px"
    :modal="false"
    aria-modal="false"
    :close-on-click-modal="false"
    modal-penetrable
    :lock-scroll="false"
    @close="closing = true"
    @closed="closing = false"
  >
    <template #header="{ titleId }">
      <div class="assistant-header">
        <span class="assistant-avatar"><AssistantMark /></span>
        <div class="assistant-identity">
          <h2 :id="titleId">竞赛搭子小助手<span>AI</span></h2>
          <p>{{ serviceLabel }}</p>
        </div>
        <button
          v-if="session.user"
          class="assistant-clear"
          type="button"
          aria-label="清空对话"
          title="清空本次对话"
          :disabled="busy || (!turns.length && !question && !preview)"
          @click="clear"
        >
          <svg viewBox="0 0 20 20" fill="none" aria-hidden="true">
            <path
              d="M10 4v12M4 10h12"
              stroke="currentColor"
              stroke-width="1.6"
              stroke-linecap="round"
            /></svg
          ><span>新对话</span>
        </button>
      </div>
    </template>
    <div class="assistant-content">
      <div ref="messageArea" class="assistant-message-area">
        <section v-if="preview && session.user" class="context-preview" aria-live="polite">
          <template v-if="status?.eligible">
            <span>本机说明 · 尚未发送</span>
            <h3>{{ preview.title }}</h3>
            <p>{{ preview.explanation }}</p>
            <nav
              v-if="localActions(preview).length"
              class="preview-links"
              aria-label="相关站内操作"
            >
              <RouterLink
                v-for="action in localActions(preview)"
                :key="action.to"
                :to="action.to"
                @click="open = false"
                >{{ action.label }}</RouterLink
              >
            </nav>
            <strong>提问草稿</strong>
            <p class="draft-preview">{{ preview.draft }}</p>
            <p v-if="turns.length || question">
              带入后将清空本轮对话和原草稿。可以先取消，保留原内容。
            </p>
            <button
              v-if="status.configured && !exhausted"
              type="button"
              class="apply-preview"
              @click="importDraft"
            >
              {{ turns.length || question ? '新对话并替换草稿' : '带入问题' }}
            </button>
          </template>
          <button class="cancel-preview" type="button" @click="preview = undefined">
            取消预览
          </button>
        </section>
        <section v-else-if="!turns.length && !pendingQuestion" class="assistant-welcome">
          <span class="assistant-welcome-mark"><AssistantMark /></span>
          <h3>你好，有什么可以帮你？</h3>
          <p>可以问我怎么找比赛、发布招募或管理履历。</p>
          <div v-if="session.user" class="assistant-examples">
            <span class="assistant-suggestions-title">试着问我</span>
            <button
              v-for="sample in examples"
              :key="sample"
              type="button"
              :disabled="busy"
              @click="question = sample"
            >
              <span>{{ sample }}</span
              ><svg viewBox="0 0 20 20" fill="none" aria-hidden="true">
                <path
                  d="m8 5 5 5-5 5"
                  stroke="currentColor"
                  stroke-width="1.6"
                  stroke-linecap="round"
                  stroke-linejoin="round"
                />
              </svg>
            </button>
          </div>
        </section>
        <section v-if="!session.user" class="assistant-login">
          <p>请使用成年账号登录后提问。</p>
          <RouterLink to="/login" @click="open = false"
            >登录后开始对话<svg viewBox="0 0 20 20" fill="none" aria-hidden="true">
              <path
                d="M4 10h12m-5-5 5 5-5 5"
                stroke="currentColor"
                stroke-width="1.6"
                stroke-linecap="round"
                stroke-linejoin="round"
              /></svg
          ></RouterLink>
        </section>
        <div class="assistant-conversation" role="log" aria-live="polite" aria-label="当前临时对话">
          <article
            v-for="(turn, index) in turns"
            :key="index"
            :class="['assistant-turn', turn.role]"
          >
            <span v-if="turn.role === 'assistant'" class="assistant-message-mark"
              ><AssistantMark
            /></span>
            <div class="assistant-message">
              <span class="assistant-role">{{
                turn.role === 'user' ? '你' : '竞赛搭子 · AI'
              }}</span>
              <p>{{ turn.content }}</p>
            </div>
          </article>
          <article v-if="pendingQuestion" class="assistant-turn user">
            <div class="assistant-message">
              <span class="assistant-role">你</span>
              <p>{{ pendingQuestion }}</p>
            </div>
          </article>
          <div v-if="pendingQuestion && busy" class="assistant-waiting" role="status">
            <span class="assistant-message-mark"><AssistantMark /></span
            ><span class="assistant-wait-dot"></span><span>正在整理操作说明…</span>
          </div>
        </div>
        <nav v-if="sources.length" aria-label="助手提供的站内入口" class="assistant-sources">
          <span>相关页面</span>
          <div>
            <RouterLink v-for="source in sources" :key="source.path" :to="source.path">{{
              source.title
            }}</RouterLink>
          </div>
        </nav>
      </div>
      <footer class="assistant-footer">
        <template v-if="session.user">
          <p v-if="statusLoading" class="assistant-status" role="status">正在核对助手状态…</p>
          <p v-else-if="denied" class="assistant-status" role="status">
            小助手仅向有效的成年登录账号开放。
          </p>
          <div v-else-if="statusError" class="assistant-error" role="alert">
            <p>暂时无法核对助手状态。{{ statusError }}</p>
            <button type="button" @click="checkAgain">重新检查</button>
          </div>
          <section
            v-else-if="status && !status.configured"
            class="assistant-unavailable"
            role="status"
          >
            <span class="assistant-state-dot"></span>
            <div>
              <strong>{{ status.priceValidUntil ? '助手计价已过期' : '助手暂未启用' }}</strong>
              <p>
                {{
                  status.priceValidUntil
                    ? '请核对计价并重启本站。'
                    : '完成本机配置后，就可以开始提问。'
                }}
              </p>
              <details class="assistant-maintenance">
                <summary>本机维护说明</summary>
                <p>{{ status.reason }}</p>
              </details>
              <button class="assistant-recheck" type="button" @click="checkAgain">重新检查</button>
            </div>
          </section>
          <p
            v-else-if="exhausted || (budgetRejected && budgetRejected === question.trim())"
            class="assistant-status"
            role="status"
          >
            {{
              exhausted
                ? '今天的共享额度已用完，明天可以继续。'
                : '剩余额度不足以发送这条问题。可以缩短问题或明天再试。'
            }}
            <button class="assistant-recheck" type="button" @click="checkAgain">刷新额度</button>
          </p>
          <p v-else-if="status?.priceExpiringSoon" class="assistant-status" role="status">
            当前计价有效至 {{ status.priceValidUntil }}，到期前请维护者核对价格。
          </p>
          <div v-if="error && !denied && !statusError" class="assistant-error" role="alert">
            <p>{{ error }}</p>
            <button
              v-if="retryQuestion && retryQuestion === question.trim() && canSend"
              type="button"
              @click="askAgain"
            >
              作为新问题重问（可能再次计费）
            </button>
          </div>
          <form class="assistant-form" @submit.prevent="send">
            <label class="assistant-sr-only" for="assistant-question">你的问题（最多1000字）</label>
            <div class="assistant-composer">
              <textarea
                id="assistant-question"
                v-model="question"
                maxlength="1000"
                rows="2"
                :disabled="busy || !!preview"
                placeholder="想了解什么？问问小助手…"
                @keydown="onQuestionKeydown"
                @compositionstart="composing = true"
                @compositionend="composing = false"
              />
              <div class="assistant-composer-actions">
                <span>{{ question.length }}/1000</span
                ><button
                  type="submit"
                  :disabled="!canSend"
                  :aria-label="busy ? '正在回答' : '发送'"
                  :title="busy ? '正在回答' : '发送'"
                >
                  <svg viewBox="0 0 20 20" fill="none" aria-hidden="true">
                    <path
                      d="M10 15V5m-4 4 4-4 4 4"
                      stroke="currentColor"
                      stroke-width="1.8"
                      stroke-linecap="round"
                      stroke-linejoin="round"
                    />
                  </svg>
                </button>
              </div>
            </div>
            <label class="assistant-confirm"
              ><input
                v-model="confirmed"
                type="checkbox"
                :disabled="busy || !!preview"
              />我同意将问题和近期对话交由第三方 AI 服务处理</label
            >
          </form>
          <p class="assistant-helper">请勿提供敏感资料。刷新页面后对话清空。</p>
        </template>
        <details class="assistant-info">
          <summary>
            <span>隐私与会话说明</span><span class="assistant-powered">AI 生成 · 临时会话</span>
          </summary>
          <p>
            {{
              status?.disclosure ??
              '问题和必要的近期对话将发送至 DeepSeek 官方处理。本站不长期保存聊天，供应商可能保留缓存等数据。请勿输入密码、联系方式或证明材料。'
            }}
          </p>
          <p>
            赛事状态或本人岗位推荐先在本机预览。带入后只按输入框内容和必要的近期对话发送，不附加原页面、身份或私人履历。关闭面板可继续对话，刷新、退出或切换账号后清空。关闭面板不会撤回已发出的调用。
          </p>
          <p v-if="status">
            今日估算剩余 ¥{{ (status.remainingMicros / 1000000).toFixed(3) }}，全站每日
            ¥1。实际费用以供应商账单为准。
            <span v-if="status.priceValidUntil">本机计价有效至 {{ status.priceValidUntil }}。</span>
          </p>
        </details>
      </footer>
    </div>
  </ElDrawer>
</template>

<style scoped src="./assistant-panel.css"></style>
