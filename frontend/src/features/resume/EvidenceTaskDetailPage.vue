<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { reviewApi, type SelectedFile } from './review-api'
import { evidenceTypes, saveEvidence } from './evidence-api'
import { ApiError, errorMessage } from '../../api/http'
import FeedbackAlert from '../../components/FeedbackAlert.vue'
import { usePageRead } from '../competition/moderation/usePageRead'
import ReadState from '../competition/moderation/ReadState.vue'
import './resume.css'
import { useReviewWrite } from './useReviewWrite'
import ReviewWriteControls from './ReviewWriteControls.vue'
import { submitEvidenceDecision, validDecisionNote, type ReviewDecision } from './decision-api'
const route = useRoute(),
  r = computed(() => String(route.params.request)),
  busy = ref(''),
  feedback = ref(''),
  decision = ref<ReviewDecision | ''>(''),
  note = ref(''),
  discard = ref(false)
const read = usePageRead(() => reviewApi.task(r.value), {
    private: true,
    reviewer: true,
    key: () => r.value,
  }),
  { session, data, loading, error, status, reviewer } = read
const command = useReviewWrite(
  () => `${route.fullPath}:${session.user?.id}:${session.authGeneration}`,
  (code, message) => {
    data.value = null
    status.value = code
    error.value = message
    note.value = ''
    decision.value = ''
  },
)
const frozen = computed(
  () =>
    command.state.busy || command.state.uncertain || command.state.blocked || command.state.done,
)
watch([decision, note], () => (command.state.confirmed = false))
async function reload() {
  discard.value = false
  command.reset()
  decision.value = ''
  note.value = ''
  data.value = null
  await read.reload()
}
function requestRead() {
  if (decision.value || note.value) discard.value = true
  else void reload()
}
function decide() {
  if (
    !data.value ||
    busy.value ||
    loading.value ||
    !decision.value ||
    !validDecisionNote(note.value)
  )
    return
  const id = r.value,
    token = read.capture(),
    input = {
      expectedRequestVersion: data.value.task.requestVersion,
      decision: decision.value,
      note: note.value.trim(),
    }
  void command.run(async (key) => {
    const receipt = await submitEvidenceDecision(id, input, key)
    if (read.current(token)) {
      data.value = null
      feedback.value = ''
      note.value = ''
      decision.value = ''
    }
    return `已收到${receipt.status === 'APPROVED' ? '通过' : '驳回'}结案回执。申请状态版本 ${receipt.requestVersion}；该任务的后续材料访问已结束。`
  })
}
watch(
  [r, () => session.user?.id, () => session.authGeneration],
  () => {
    busy.value = ''
    feedback.value = ''
    note.value = ''
    decision.value = ''
    discard.value = false
  },
  { flush: 'sync' },
)
async function download(f: SelectedFile) {
  if (busy.value || !data.value || frozen.value) return
  const token = read.capture()
  busy.value = f.fileId
  feedback.value = ''
  try {
    const blob = await reviewApi.download(r.value, f)
    if (read.current(token)) {
      saveEvidence(blob, { id: f.fileId, mediaType: f.mediaType })
      feedback.value = '已交给浏览器下载，请核对下载记录。'
    }
  } catch (e) {
    if (read.current(token)) {
      feedback.value = errorMessage(e)
      if (e instanceof ApiError && [401, 403, 404].includes(e.status)) {
        data.value = null
        status.value = e.status
        error.value = feedback.value
      }
    }
  } finally {
    if (read.current(token)) busy.value = ''
  }
}
</script>
<template>
  <div class="page-container account-page resume-page">
    <div class="breadcrumb">
      <RouterLink to="/admin/evidence-review-tasks">审核任务列表</RouterLink>
    </div>
    <div class="page-title-row">
      <div>
        <h1>已领取材料审阅</h1>
        <p>仅本任务必要内容 · 访问会记录成功授权审计</p>
      </div>
      <ElButton
        :disabled="
          loading || !!busy || command.state.busy || command.state.uncertain || command.state.done
        "
        @click="requestRead"
        >重新核对访问权限</ElButton
      >
    </div>
    <section v-if="discard" class="form-card" role="alert">
      <p>重新读取会清除未提交的决定与说明，是否继续？</p>
      <ElButton @click="reload">放弃草稿并重新读取</ElButton
      ><ElButton @click="discard = false">继续编辑</ElButton>
    </section>
    <section v-if="command.state.done" class="form-card resume-content" aria-label="审核结案回执">
      <h2>审核结案回执</h2>
      <FeedbackAlert :message="command.state.message" type="success" />
      <p>
        本页已清除任务正文和材料列表。回执不是主办方确认，也不会公开用户经历或将结论沿用到新版。
      </p>
      <RouterLink to="/admin/evidence-review-tasks" class="text-link">返回审核任务列表</RouterLink>
    </section>
    <ReadState
      v-else
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      :forbidden="!!session.user && !reviewer"
      @retry="read.retry"
      ><section v-if="data" class="form-card resume-content">
        <h2 class="resume-text">{{ data.content.title }}</h2>
        <p>
          内容第 {{ data.task.contentVersion }} 版 · 申请状态版本 {{ data.task.requestVersion }} ·
          用户自述，尚未形成审核结论。
        </p>
        <dl class="resume-details">
          <dt>领域</dt>
          <dd>{{ data.content.categoryCode }}</dd>
          <template v-if="!data.award"
            ><dt>本人填写的角色</dt>
            <dd class="resume-text">{{ data.content.roleText || '未填写' }}</dd>
            <dt>成果</dt>
            <dd class="resume-text">{{ data.content.resultText || '未填写' }}</dd></template
          ><template v-else
            ><dt>目标奖项</dt>
            <dd class="resume-text">{{ data.award.name }}</dd>
            <dt>自填等级与日期</dt>
            <dd>
              {{ data.award.levelText || '未填写' }} · {{ data.award.awardedOn || '未填写' }}
            </dd></template
          >
        </dl>
        <h2 class="resume-link-heading">本次获授权材料</h2>
        <FeedbackAlert :message="feedback" />
        <ol class="resume-history">
          <li v-for="(f, i) in data.files" :key="f.fileId">
            <p>材料 {{ i + 1 }} · {{ evidenceTypes[f.mediaType] }} · {{ f.byteSize }} 字节</p>
            <ElButton :loading="busy === f.fileId" :disabled="!!busy || frozen" @click="download(f)"
              >下载授权材料 {{ i + 1 }}</ElButton
            >
          </li>
        </ol>
        <p>
          每次请求均由服务器重新核对授权，撤回后后续访问将被拒绝。已获准发送的字节与下载副本无法回收，请勿转发或另作他用。
        </p>
        <form class="resume-form" @submit.prevent="decide">
          <h2 class="resume-link-heading">提交材料审核结论</h2>
          <p>
            仅核对本次版本、目标和所选材料；通过不代表主办方确认，驳回不等于认定造假。结案后不能撤回或改写结论，后续审核访问立即结束。
          </p>
          <fieldset :disabled="!!busy || frozen">
            <label
              >审核决定（必选）
              <select v-model="decision" class="native-control">
                <option value="">请选择结论</option>
                <option value="APPROVED">通过</option>
                <option value="REJECTED">驳回</option>
              </select>
            </label>
            <label
              >审核说明（必填，1～1000字）
              <textarea
                v-model="note"
                rows="5"
                class="native-control"
                aria-describedby="decision-note-help"
              />
            </label>
            <p id="decision-note-help">
              去除首尾空白后 {{ [...note.trim()].length }} / 1000
              字。请说明核对依据或缺项，勿填无关个人信息。
            </p>
            <p v-if="note && !validDecisionNote(note)" role="alert">
              说明须为1～1000字有效文本，不能全为空白或含不支持的控制字符。
            </p>
          </fieldset>
          <ReviewWriteControls
            :command="command"
            @confirm="command.state.confirmed = $event"
            label="确认提交审核结论"
            confirmation="我确认已核对本次版本、目标及所选材料，并理解结案后不能改写或继续访问材料"
            :disabled="!!busy || !decision || !validDecisionNote(note)"
            @perform="decide"
          />
        </form></section
    ></ReadState>
  </div>
</template>
