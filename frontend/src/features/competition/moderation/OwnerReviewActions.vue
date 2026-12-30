<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { ElButton } from 'element-plus'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import type { CompetitionDraft } from '../drafts/types'
import { moderationApi } from './api'
import { actionKeys, publicationLabel, reviewLabel } from './actionKeys'
import { ApiError, errorMessage } from '../../../api/http'
import { useSessionStore } from '../../../stores/session'
const props = defineProps<{ draft: CompetitionDraft; disabled: boolean; dirty: boolean }>()
const emit = defineEmits<{ changed: []; busy: [value: boolean]; conflict: [] }>()
const session = useSessionStore(),
  busy = ref(false),
  feedback = ref('')
const keys = actionKeys()
let generation = 0
onBeforeUnmount(() => generation++)
watch([() => session.user?.id, () => session.authGeneration, () => props.draft.id], () => {
  generation++
  keys.clear()
  busy.value = false
  feedback.value = ''
})
async function act(action: 'submit' | 'withdraw' | 'revisions') {
  if (busy.value || props.disabled || !session.user) return
  if (action === 'submit' && props.draft.publicationStatus === 'ARCHIVED') return
  const token = generation,
    user = session.user.id,
    auth = session.authGeneration,
    id = props.draft.id
  const current = () =>
    token === generation &&
    session.user?.id === user &&
    session.authGeneration === auth &&
    props.draft.id === id
  const body = { expectedVersion: props.draft.version }
  busy.value = true
  emit('busy', true)
  feedback.value = ''
  try {
    await moderationApi.ownerAction(
      id,
      action,
      body.expectedVersion,
      keys.forRequest(action, id, body),
    )
    if (!current()) return
    keys.clear()
    emit('changed')
  } catch (cause) {
    if (!current()) return
    feedback.value = errorMessage(cause)
    if (cause instanceof ApiError && [401, 409].includes(cause.status)) emit('conflict')
    if (cause instanceof ApiError && cause.status === 0)
      feedback.value += ' 请先读取服务器状态；若仍需重试相同操作，将使用同一个请求标识。'
  } finally {
    if (current()) {
      busy.value = false
      emit('busy', false)
    }
  }
}
</script>
<template>
  <section class="review-owner-actions">
    <h2>提交与审核</h2>
    <p>
      当前第{{ draft.revisionNo }}版：{{ reviewLabel(draft.reviewStatus) }} · 赛事整体：{{
        publicationLabel(draft.publicationStatus)
      }}
    </p>
    <p v-if="draft.reviewNote" class="review-reason">审核意见：{{ draft.reviewNote }}</p>
    <FeedbackAlert :message="feedback" />
    <p v-if="draft.publicationStatus === 'ARCHIVED'" class="review-reason">
      赛事已归档。可准备新修订，解除归档后仍需重新提交并通过审核，不能直接恢复旧公开版。
    </p>
    <template v-if="draft.reviewStatus === 'DRAFT'">
      <p>
        请先保存内容，再提交审核。提交后本版内容锁定；已公开赛事的新版本提交后会暂停公开，直到复审通过。
      </p>
      <p v-if="dirty" role="status">有尚未保存的修改，请先保存草稿。</p>
      <ElButton
        type="primary"
        :loading="busy"
        :disabled="disabled || dirty || draft.publicationStatus === 'ARCHIVED'"
        @click="act('submit')"
        >提交审核</ElButton
      >
    </template>
    <template v-else-if="draft.reviewStatus === 'PENDING'">
      <p>本版正在等待审核，不能修改正文。撤回后需创建新修订；撤回不会恢复暂停的公开版本。</p>
      <ElButton :loading="busy" :disabled="disabled" @click="act('withdraw')">撤回审核</ElButton>
    </template>
    <template v-else-if="['APPROVED', 'REJECTED', 'WITHDRAWN'].includes(draft.reviewStatus)">
      <p>本版内容保留为历史快照。创建新修订后再编辑，已通过的平台审核不自动转移到新版。</p>
      <ElButton :loading="busy" :disabled="disabled" @click="act('revisions')">创建新修订</ElButton>
    </template>
  </section>
</template>
