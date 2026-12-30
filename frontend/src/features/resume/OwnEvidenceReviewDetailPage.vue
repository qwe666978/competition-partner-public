<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { reviewApi } from './review-api'
import { evidenceTypes } from './evidence-api'
import { reviewStatusLabels } from './decision-api'
import { usePageRead } from '../competition/moderation/usePageRead'
import ReadState from '../competition/moderation/ReadState.vue'
import { useReviewWrite } from './useReviewWrite'
import ReviewWriteControls from './ReviewWriteControls.vue'
import './resume.css'
const route = useRoute(),
  id = computed(() => String(route.params.id)),
  v = computed(() => Number(route.params.version)),
  r = computed(() => String(route.params.request))
const read = usePageRead(() => reviewApi.detail(id.value, v.value, r.value), {
    private: true,
    key: () => `${id.value}:${v.value}:${r.value}`,
  }),
  { session, data, loading, error, status } = read
const command = useReviewWrite(
  () => `${route.fullPath}:${session.user?.id}:${session.authGeneration}`,
  (code, message) => {
    data.value = null
    status.value = code
    error.value = message
  },
)
async function reload() {
  command.reset()
  await read.reload()
}
function withdraw() {
  if (!data.value || data.value.request.status !== 'PENDING') return
  const exp = id.value,
    version = v.value,
    request = r.value,
    expected = data.value.request.requestVersion
  void command.run(async (key) => {
    await reviewApi.withdraw(exp, version, request, expected, key)
    return '已收到撤回回执。请重新读取核对当前状态；原文件和历史保留。'
  })
}
</script>
<template>
  <div class="page-container account-page resume-page">
    <div class="breadcrumb">
      <RouterLink :to="`/account/experiences/${id}/revisions/${v}/evidence-reviews`"
        >审核申请列表</RouterLink
      >
    </div>
    <div class="page-title-row">
      <div>
        <h1>本人审核申请记录</h1>
        <p>明确内容版本与固定材料范围</p>
      </div>
      <ElButton :disabled="loading || command.state.busy || command.state.uncertain" @click="reload"
        >重新读取当前状态</ElButton
      >
    </div>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="read.retry"
      ><section v-if="data" class="form-card resume-content">
        <h2>{{ reviewStatusLabels[data.request.status] }}</h2>
        <p>
          内容第 {{ data.request.contentVersion }} 版 ·
          {{ data.request.awardId ? '指定奖项' : '整条经历' }} · 申请状态版本
          {{ data.request.requestVersion }}
        </p>
        <p>
          授权时间：{{ new Date(data.request.consentedAt).toLocaleString('zh-CN') }} ·
          {{ data.request.policyVersion }}
        </p>
        <p v-if="data.request.withdrawnAt">
          撤回时间：{{ new Date(data.request.withdrawnAt).toLocaleString('zh-CN') }}
        </p>
        <section v-if="data.conclusion" aria-label="本次材料审核结论">
          <p>结案时间：{{ new Date(data.conclusion.reviewedAt).toLocaleString('zh-CN') }}</p>
          <h3>审核说明</h3>
          <p class="resume-text">{{ data.conclusion.note }}</p>
          <p>
            本结论仅针对本次内容版本、目标和固定材料，属于平台材料审核，不代表主办方确认，也不自动公开或沿用到新版。驳回不等于认定造假。
          </p>
          <p>审核员后续正文及材料访问已结束，原文件和历史保留。</p>
          <p v-if="data.request.status === 'APPROVED'">
            同版同目标不能重复申请；修改内容产生新版后可重新申请。
          </p>
          <template v-else>
            <p>可返回申请页重新选择材料并明确授权，创建新申请；旧结论不会被改写。</p>
            <RouterLink
              :to="`/account/experiences/${id}/revisions/${v}/evidence-reviews`"
              class="text-link"
              >重新选择材料并申请</RouterLink
            >
          </template>
        </section>
        <h2>固定授权材料</h2>
        <ol class="resume-history">
          <li v-for="(f, i) in data.files" :key="f.fileId">
            材料 {{ i + 1 }} · {{ evidenceTypes[f.mediaType] }} · {{ f.byteSize }} 字节
          </li>
        </ol>
        <p>后来上传的材料不自动加入。材料本身仍仅通过原本人材料页面或获分配的审核任务访问。</p>
        <template v-if="data.request.status === 'PENDING'"
          ><p>
            撤回会阻止后续审核访问；已发送的内容或已下载副本无法收回。原文件和申请历史不会删除。
          </p>
          <ReviewWriteControls
            :command="command"
            @confirm="command.state.confirmed = $event"
            label="撤回审核授权"
            confirmation="我确认撤回本次待审申请与后续访问授权，保留文件和历史"
            @perform="withdraw"
        /></template></section
    ></ReadState>
  </div>
</template>
