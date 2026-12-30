<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { ElButton, ElSkeleton } from 'element-plus'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { useSessionStore } from '../../../stores/session'
import { draftApi } from './api'
import type { CompetitionCategory, CompetitionDraft, DraftContent, DraftIdentity } from './types'
import {
  cleanContent,
  cleanIdentity,
  emptyContent,
  emptyIdentity,
  validateContent,
  validateIdentity,
} from './validation'
import IdentityFields from './IdentityFields.vue'
import ContentFields from './ContentFields.vue'
import TimeSourceFields from './TimeSourceFields.vue'
import OwnerReviewActions from '../moderation/OwnerReviewActions.vue'
import OwnerPublicationHistory from '../publication/OwnerPublicationHistory.vue'
import OwnerArchiveAppeals from '../publication/OwnerArchiveAppeals.vue'
import { reviewLabel, publicationLabel } from '../moderation/actionKeys'

const session = useSessionStore()
const route = useRoute()
const router = useRouter()
const draftId = computed(() => (typeof route.params.id === 'string' ? route.params.id : null))
const isNew = computed(() => !draftId.value)
const identity = ref<DraftIdentity>(emptyIdentity())
const content = ref<DraftContent>(emptyContent())
const saved = ref<CompetitionDraft | null>(null)
const categories = ref<CompetitionCategory[]>([])
const ready = ref(false)
const loading = ref(false)
const saving = ref(false)
const actionBusy = ref(false)
const loadError = ref('')
const feedback = ref('')
const success = ref(false)
const errors = ref<string[]>([])
const needsLogin = ref(false)
const conflict = ref(false)
const notFound = ref(false)
let generation = 0
const editable = computed(() => !saved.value || saved.value.reviewStatus === 'DRAFT')
const dirty = computed(
  () =>
    !!saved.value &&
    JSON.stringify(cleanContent(content.value)) !== JSON.stringify(saved.value.content),
)
onBeforeUnmount(() => generation++)
function takeSnapshot() {
  return {
    token: generation,
    userId: session.user?.id,
    authGeneration: session.authGeneration,
    id: draftId.value,
  }
}
function current(snapshot: ReturnType<typeof takeSnapshot>) {
  return (
    snapshot.token === generation &&
    snapshot.userId === session.user?.id &&
    snapshot.authGeneration === session.authGeneration &&
    snapshot.id === draftId.value
  )
}
function applyDraft(draft: CompetitionDraft) {
  saved.value = draft
  identity.value = { ...draft.identity }
  content.value = { ...draft.content }
}
async function load() {
  if (!session.user || loading.value || saving.value) return
  const snapshot = takeSnapshot()
  loading.value = true
  loadError.value = ''
  feedback.value = ''
  errors.value = []
  try {
    const [dictionary, draft] = await Promise.all([
      draftApi.categories(),
      snapshot.id ? draftApi.read(snapshot.id) : Promise.resolve(null),
    ])
    if (!current(snapshot)) return
    categories.value = dictionary
    if (draft) applyDraft(draft)
    else {
      identity.value = emptyIdentity()
      content.value = emptyContent()
      saved.value = null
    }
    ready.value = true
    conflict.value = false
    needsLogin.value = false
    notFound.value = false
  } catch (error) {
    if (!current(snapshot)) return
    loadError.value = errorMessage(error)
    needsLogin.value = error instanceof ApiError && error.status === 401
    notFound.value = error instanceof ApiError && error.status === 404
  } finally {
    if (current(snapshot)) {
      loading.value = false
      // A successful state action may unmount its child while this read shows the skeleton.
      actionBusy.value = false
    }
  }
}
watch(
  [() => session.user?.id, () => session.authGeneration, draftId],
  () => {
    generation++
    ready.value = false
    loading.value = false
    saving.value = false
    actionBusy.value = false
    identity.value = emptyIdentity()
    content.value = emptyContent()
    saved.value = null
    categories.value = []
    loadError.value = ''
    feedback.value = ''
    errors.value = []
    success.value = false
    needsLogin.value = false
    conflict.value = false
    notFound.value = false
    if (session.user) void load()
  },
  { immediate: true },
)
async function reload() {
  if (session.user) await load()
  else await session.restoreSession()
}
async function save() {
  if (
    !session.user ||
    !ready.value ||
    saving.value ||
    actionBusy.value ||
    loading.value ||
    conflict.value ||
    needsLogin.value ||
    !editable.value
  )
    return
  success.value = false
  feedback.value = ''
  errors.value = [
    ...(isNew.value ? validateIdentity(identity.value) : []),
    ...validateContent(content.value, categories.value),
  ]
  if (errors.value.length) return
  const snapshot = takeSnapshot()
  saving.value = true
  try {
    const result =
      snapshot.id && saved.value
        ? await draftApi.update(snapshot.id, saved.value.version, cleanContent(content.value))
        : await draftApi.create({
            identity: cleanIdentity(identity.value),
            content: cleanContent(content.value),
          })
    if (!current(snapshot)) return
    if (!snapshot.id) {
      // Read again on the stable route. Never treat a client-generated object as saved content.
      await router.replace({ name: 'competition-draft-edit', params: { id: result.id } })
    } else {
      applyDraft(result)
      success.value = true
      feedback.value = '草稿已保存：当前修订尚未提交审核。'
    }
  } catch (error) {
    if (!current(snapshot)) return
    feedback.value = errorMessage(error)
    if (error instanceof ApiError) {
      needsLogin.value = error.status === 401
      conflict.value = ['DRAFT_VERSION_CONFLICT', 'DRAFT_NOT_EDITABLE'].includes(error.details.code)
      if (conflict.value)
        feedback.value =
          '草稿已在其他页面更新或状态已变化。本页输入已保留，尚未保存。请先复制需保留的内容，再手动读取服务器版本。'
      errors.value = [...new Set(Object.values(error.details.fieldErrors ?? {}))]
    }
  } finally {
    if (current(snapshot)) saving.value = false
  }
}
</script>

<template>
  <div class="page-container account-page draft-page">
    <div class="breadcrumb">
      <RouterLink to="/account/competition-drafts">我的赛事草稿</RouterLink><span>/</span
      ><span>{{ isNew ? '新建草稿' : '查看与编辑' }}</span>
    </div>
    <div class="page-title-row">
      <div>
        <span class="eyebrow">从来源开始记录</span>
        <h1>{{ isNew ? '新建赛事草稿' : '编辑赛事草稿' }}</h1>
        <p>编辑当前修订，提交后保留内容快照。站内组队不等于官方报名。</p>
      </div>
      <span class="privacy-badge">本人投稿管理</span>
    </div>
    <ElSkeleton
      v-if="!session.initialized || session.loading || loading"
      :rows="8"
      animated
      class="form-card"
      aria-label="正在读取赛事草稿"
    />
    <section v-else-if="session.error" class="empty-state form-card">
      <h2>暂时无法确认登录状态</h2>
      <FeedbackAlert :message="session.error" /><ElButton @click="reload">重新加载</ElButton>
    </section>
    <section v-else-if="!session.user || (needsLogin && !ready)" class="empty-state form-card">
      <h2>登录后管理赛事草稿</h2>
      <p>赛事草稿只向本人开放。</p>
      <RouterLink to="/login" class="button-link primary">去登录</RouterLink>
    </section>
    <section v-else-if="!ready" class="empty-state form-card">
      <h2>{{ notFound ? '未找到这份草稿' : '暂时无法读取赛事草稿' }}</h2>
      <FeedbackAlert :message="loadError" />
      <p v-if="notFound">草稿可能不存在，或不属于当前账号。</p>
      <ElButton v-else @click="reload">重新加载</ElButton
      ><RouterLink to="/account/competition-drafts" class="text-link">返回我的草稿</RouterLink>
    </section>
    <form v-else class="form-card draft-form" novalidate @submit.prevent="save">
      <p class="matching-disclosure">
        保存与提交审核是两个步骤。审核通过才公开；已公开赛事的新修订提交后暂停公开，复审通过才恢复。平台审核不是官方认证。
      </p>
      <p v-if="saved" class="draft-state">
        当前修订：{{ reviewLabel(saved.reviewStatus) }} · 赛事整体：{{
          publicationLabel(saved.publicationStatus)
        }}
      </p>
      <p
        v-if="saved?.reviewStatus === 'DRAFT' && saved.publicationStatus === 'PUBLISHED'"
        class="draft-hint"
      >
        当前修订仍未公开，赛事展示的是旧已审版。提交当前修订后暂停公开，复审通过才替换。
      </p>
      <p
        v-if="saved?.reviewStatus === 'DRAFT' && saved.publicationStatus === 'SUSPENDED'"
        class="draft-hint"
      >
        当前修订是待提交的草稿，赛事整体仍暂停公开，复审通过才恢复。
      </p>
      <FeedbackAlert :message="loadError" />
      <FeedbackAlert :message="feedback" :type="success ? 'success' : 'error'" />
      <ul v-if="errors.length" role="alert" class="validation-list">
        <li v-for="message in errors" :key="message">{{ message }}</li>
      </ul>
      <RouterLink v-if="needsLogin" to="/login" class="text-link"
        >登录已失效，先复制输入再重新登录</RouterLink
      >
      <p v-if="!editable" role="status">当前状态不能编辑，请读取服务器版本核对。</p>
      <IdentityFields
        :key="`identity-${generation}`"
        v-model="identity"
        :disabled="saving || actionBusy"
        :existing="!isNew"
      />
      <ContentFields
        v-model="content"
        :categories="categories"
        :disabled="saving || actionBusy || !editable"
      />
      <TimeSourceFields
        v-model="content"
        :disabled="saving || actionBusy || !editable"
        :verified-at="saved?.sourceVerifiedAt ?? null"
        :announcement-host="saved?.announcementHost ?? null"
        :registration-host="saved?.registrationHost ?? null"
      />
      <div class="form-actions">
        <ElButton
          type="primary"
          native-type="submit"
          :loading="saving"
          :disabled="conflict || needsLogin || actionBusy || !editable"
          >{{ isNew ? '创建并保存草稿' : '保存草稿' }}</ElButton
        ><ElButton :disabled="saving || actionBusy" @click="reload"
          >读取服务器版本（放弃本页修改）</ElButton
        ><RouterLink to="/account/competition-drafts" class="text-link">返回我的草稿</RouterLink>
      </div>
      <OwnerReviewActions
        v-if="saved"
        :key="`actions-${generation}`"
        :draft="saved"
        :disabled="saving || conflict || needsLogin"
        :dirty="dirty"
        @busy="actionBusy = $event"
        @changed="load"
        @conflict="conflict = true"
      />
    </form>
    <OwnerPublicationHistory
      v-if="saved && ready && !needsLogin && !notFound"
      :id="saved.id"
      :refresh-key="saved.version"
    />
    <OwnerArchiveAppeals
      v-if="saved && ready && !needsLogin && !notFound"
      :id="saved.id"
      :refresh-key="saved.version"
    />
  </div>
</template>
