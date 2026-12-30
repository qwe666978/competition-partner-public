<script setup lang="ts">
import { computed, ref, shallowRef, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { ApiError, errorMessage } from '../../api/http'
import FeedbackAlert from '../../components/FeedbackAlert.vue'
import { usePageRead } from '../competition/moderation/usePageRead'
import ReadState from '../competition/moderation/ReadState.vue'
import {
  evidenceApi,
  evidenceTypes,
  fileIssue,
  saveEvidence,
  type EvidenceItem,
} from './evidence-api'
import './resume.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? '')),
  version = computed(() => Number(route.params.version))
const { session, data, loading, error, status, capture, current, reload, retry } = usePageRead(
  () => evidenceApi.context(id.value, version.value),
  { private: true, key: () => `${id.value}:${route.params.version}` },
)
const file = shallowRef<File | null>(null),
  award = ref(''),
  confirmed = ref(false),
  busy = ref(false),
  downloading = ref(''),
  blocked = ref(false),
  discard = ref(false),
  feedback = ref(''),
  inputKey = ref(0),
  saved = shallowRef<EvidenceItem | null>(null),
  pending = shallowRef<{ file: File; awardId: string | null; key: string } | null>(null)
const disabled = computed(
  () =>
    busy.value ||
    !!downloading.value ||
    loading.value ||
    !!error.value ||
    !data.value ||
    !!pending.value ||
    blocked.value ||
    !!saved.value ||
    data.value.view.files.length >= 5,
)
const issue = computed(() => (file.value ? fileIssue(file.value) : ''))
function clearSelection() {
  file.value = null
  award.value = ''
  confirmed.value = false
  inputKey.value++
}
watch(
  [id, version, () => session.user?.id, () => session.authGeneration],
  () => {
    clearSelection()
    pending.value = null
    saved.value = null
    feedback.value = ''
    busy.value = blocked.value = discard.value = false
    downloading.value = ''
  },
  { flush: 'sync' },
)
watch([file, award], () => (confirmed.value = false), { flush: 'sync' })
function select(event: Event) {
  file.value = (event.target as HTMLInputElement).files?.[0] ?? null
}
function denied(cause: unknown) {
  const code = cause instanceof ApiError ? cause.status : 0
  if ([401, 403, 404].includes(code)) {
    status.value = code
    error.value = errorMessage(cause)
    data.value = null
    clearSelection()
    pending.value = null
    saved.value = null
  }
  return code
}
async function reread() {
  if (busy.value || downloading.value) return
  const token = capture()
  discard.value = false
  await reload()
  if (current(token) && error.value && [401, 403, 404].includes(status.value)) {
    denied(new ApiError(status.value, { code: 'EVIDENCE_UNAVAILABLE', message: error.value }))
  }
  if (current(token) && !error.value && data.value) {
    clearSelection()
    pending.value = null
    saved.value = null
    blocked.value = false
    feedback.value = '已读取指定版本，请重新选择并核对材料；读取不代表上次上传成功。'
  }
}
function requestRead() {
  if (file.value || pending.value || blocked.value) discard.value = true
  else void reread()
}
async function upload(replay = false) {
  if (
    !data.value ||
    !session.user ||
    busy.value ||
    downloading.value ||
    loading.value ||
    error.value ||
    blocked.value ||
    saved.value ||
    (replay
      ? !pending.value
      : disabled.value || !confirmed.value || !file.value || !!fileIssue(file.value))
  )
    return
  if (!pending.value)
    pending.value = { file: file.value!, awardId: award.value || null, key: crypto.randomUUID() }
  const command = pending.value,
    token = capture()
  busy.value = true
  feedback.value = ''
  try {
    const result = await evidenceApi.upload(
      id.value,
      version.value,
      command.file,
      command.awardId,
      command.key,
      data.value.view.files,
    )
    if (current(token)) {
      saved.value = result
      pending.value = null
      clearSelection()
      feedback.value = `材料已上传到第 ${result.version} 版，尚未提交审核。`
    }
  } catch (cause) {
    if (!current(token)) return
    feedback.value = errorMessage(cause)
    confirmed.value = false
    const code = denied(cause)
    if (code === 0 || code >= 500)
      feedback.value += ' 上传结果尚未确认；只可手动重试原文件、目标和操作键。'
    else {
      pending.value = null
      if (code === 409 || code === 429) {
        blocked.value = true
        feedback.value += ' 请重新读取后核对。'
      }
    }
  } finally {
    if (current(token)) busy.value = false
  }
}
async function download(item: EvidenceItem) {
  if (busy.value || downloading.value || loading.value || !data.value || error.value) return
  const token = capture()
  downloading.value = item.id
  feedback.value = ''
  try {
    const blob = await evidenceApi.download(item)
    if (current(token)) {
      saveEvidence(blob, item)
      feedback.value = '已交给浏览器下载，请在浏览器下载记录中核对。'
    }
  } catch (cause) {
    if (current(token)) {
      feedback.value = errorMessage(cause)
      denied(cause)
    }
  } finally {
    if (current(token)) downloading.value = ''
  }
}
</script>
<template>
  <div class="page-container account-page resume-page">
    <div class="breadcrumb">
      <RouterLink :to="`/account/experiences/${id}`">经历详情</RouterLink><span>/</span
      ><span>私有材料</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>第 {{ version }} 版私有材料</h1>
        <p>仅自己可见 · 上传不代表材料已审核或官方认证。</p>
      </div>
      <ElButton :disabled="busy || loading || !!downloading" @click="requestRead"
        >重新读取材料</ElButton
      >
    </div>
    <section v-if="discard" class="form-card" role="alert">
      <p>重新读取会放弃本页文件选择和未确认请求。是否继续？</p>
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
      <section v-if="data" class="form-card resume-content">
        <p>
          材料绑定本页指定的第
          {{ data.view.version }}
          版及可选奖项。上传不会修改经历内容；之后生成的新版本不会自动沿用材料。
        </p>
        <FeedbackAlert
          :message="feedback"
          :type="
            saved || feedback.startsWith('已交给')
              ? 'success'
              : feedback.startsWith('已读取')
                ? 'info'
                : 'error'
          "
        />
        <template v-if="saved"
          ><h2>本次上传回执</h2>
          <p>{{ evidenceTypes[saved.mediaType] }} · {{ saved.byteSize }} 字节 · 尚未审核</p>
          <ElButton :disabled="!!downloading" @click="download(saved)">下载本次材料</ElButton>
          <p>下方列表是上传前读取的状态。重新读取后可查看最新列表或继续上传。</p></template
        >
        <RouterLink
          :to="`/account/experiences/${id}/revisions/${version}/evidence-reviews`"
          class="text-link"
          >申请审核或查看授权记录</RouterLink
        >
        <h2 class="resume-link-heading">已关联材料</h2>
        <p>读取时 {{ data.view.files.length }} / 5 份；空列表不代表没有参赛或获奖证明。</p>
        <p v-if="!data.view.files.length">本版本暂未关联材料。</p>
        <ol v-else class="resume-history">
          <li v-for="(f, index) in data.view.files" :key="f.id">
            <h3>材料 {{ index + 1 }} · {{ evidenceTypes[f.mediaType] }}</h3>
            <p class="resume-text">
              {{ f.byteSize }} 字节 ·
              {{
                f.awardId
                  ? '关联奖项：' + data.awards.find((a) => a.awardId === f.awardId)?.name
                  : '关联本经历版本'
              }}
              · 尚未审核
            </p>
            <p>{{ new Date(f.createdAt).toLocaleString('zh-CN', { hour12: false }) }}</p>
            <ElButton
              :disabled="busy || !!downloading"
              :loading="downloading === f.id"
              @click="download(f)"
              >下载材料 {{ index + 1 }}</ElButton
            >
          </li>
        </ol>
        <template v-if="!saved"
          ><h2 class="resume-link-heading">上传到本版本</h2>
          <p>
            PDF、JPEG、PNG，单份最多10MB，每版本合计最多5份。PDF不支持加密、表单或活动内容，最多100页；图片最多2500万像素。
          </p>
          <p>
            请先遮盖无关的联系方式、证件号码等私人信息。可独立申请材料审核，平台结论不代表官方认证；暂不支持移除或公开材料，文件解析不等于病毒查杀。
          </p>
          <p v-if="data.view.files.length >= 5">该版本已达到5份上限，暂不能继续上传。</p>
          <form class="resume-form" @submit.prevent="upload()">
            <fieldset :disabled="disabled">
              <label for="evidence-file"
                >选择材料（必填）<input
                  id="evidence-file"
                  :key="inputKey"
                  type="file"
                  class="native-control"
                  accept="application/pdf,image/jpeg,image/png"
                  @change="select"
              /></label>
              <FeedbackAlert :message="issue" />
              <label for="evidence-award"
                >材料用途<select id="evidence-award" v-model="award" class="native-control">
                  <option value="">本经历版本</option>
                  <option v-for="a in data.awards" :key="a.awardId" :value="a.awardId">
                    奖项：{{ a.name }}
                  </option>
                </select></label
              >
              <label class="resume-confirm"
                ><input
                  v-model="confirmed"
                  type="checkbox"
                  :disabled="!file || !!issue"
                />我确认上传到第 {{ version }} 版，且材料仅自己可见</label
              >
              <ElButton
                type="primary"
                native-type="submit"
                :loading="busy"
                :disabled="disabled || !file || !!issue || !confirmed"
                >上传私有材料</ElButton
              >
            </fieldset>
          </form>
        </template>
        <div v-if="pending && !busy">
          <p>原文件仅保留在本页内存；刷新或离开页面会失去原请求恢复入口。</p>
          <ElButton :disabled="busy || loading" @click="upload(true)">重试原材料上传</ElButton>
        </div>
        <nav class="resume-link-nav">
          <RouterLink :to="`/account/experiences/${id}`" class="text-link">返回经历详情</RouterLink
          ><RouterLink :to="`/account/experiences/${id}/history`" class="text-link"
            >查看内容历史</RouterLink
          >
        </nav>
      </section>
    </ReadState>
  </div>
</template>
<style scoped>
select.native-control {
  min-width: 0;
}
</style>
