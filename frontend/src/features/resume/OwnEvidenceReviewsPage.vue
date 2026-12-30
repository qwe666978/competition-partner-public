<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { reviewApi, type SubmitReview } from './review-api'
import { evidenceTypes } from './evidence-api'
import { reviewStatusLabels } from './decision-api'
import { usePageRead } from '../competition/moderation/usePageRead'
import ReadState from '../competition/moderation/ReadState.vue'
import { useReviewWrite } from './useReviewWrite'
import ReviewWriteControls from './ReviewWriteControls.vue'
import './resume.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? '')),
  v = computed(() => Number(route.params.version)),
  page = ref(1),
  award = ref(''),
  selected = ref<string[]>([]),
  discard = ref(false),
  result = ref('')
const read = usePageRead(() => reviewApi.ownerContext(id.value, v.value, page.value), {
  private: true,
  key: () => `${id.value}:${v.value}:${page.value}`,
})
const { session, data, loading, error, status } = read,
  identity = () =>
    `${id.value}:${v.value}:${page.value}:${session.user?.id}:${session.authGeneration}`
const command = useReviewWrite(identity, (code, message) => {
  data.value = null
  error.value = message
  status.value = code
  selected.value = []
  result.value = ''
})
const available = computed(
  () => data.value?.view.files.filter((f) => f.awardId === (award.value || null)) ?? [],
)
watch(award, () => {
  selected.value = []
  command.state.confirmed = false
})
watch(selected, () => (command.state.confirmed = false), { deep: true })
watch(identity, () => {
  selected.value = []
  award.value = ''
  result.value = ''
  discard.value = false
})
async function reload() {
  discard.value = false
  selected.value = []
  award.value = ''
  result.value = ''
  command.reset()
  await read.reload()
}
function requestRead() {
  if (selected.value.length || command.state.uncertain) discard.value = true
  else void reload()
}
function submit() {
  if (
    !data.value ||
    !selected.value.length ||
    selected.value.length > 5 ||
    selected.value.some((id) => !available.value.some((f) => f.id === id))
  )
    return
  const body: SubmitReview = {
      awardId: award.value || null,
      policyVersion: 'EVIDENCE_REVIEW_V1',
      fileIds: [...selected.value].sort(),
      consentAccepted: true,
    },
    who = identity(),
    exp = id.value,
    version = v.value
  void command.run(async (key) => {
    const receipt = await reviewApi.submit(exp, version, body, key)
    if (identity() === who) result.value = receipt.requestId
    return '已收到提交回执。请打开申请记录核对当前状态；回执不代表审核通过。'
  })
}
</script>
<template>
  <div class="page-container account-page resume-page">
    <div class="breadcrumb">
      <RouterLink :to="`/account/experiences/${id}/revisions/${v}/evidence`">私有材料</RouterLink
      ><span>/</span><span>审核申请</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>第 {{ v }} 版材料审核申请</h1>
        <p>独立授权 · 固定所选清单 · 不代表官方认证</p>
      </div>
      <ElButton :disabled="command.state.busy || loading" @click="requestRead"
        >重新读取申请</ElButton
      >
    </div>
    <section v-if="discard" class="form-card" role="alert">
      <p>重新读取会放弃所选材料和未确认请求，是否继续？</p>
      <ElButton @click="reload">确认放弃并重新读取</ElButton
      ><ElButton @click="discard = false">保留当前选择</ElButton>
    </section>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="read.retry"
      ><section v-if="data" class="form-card resume-content">
        <h2>选择本次授权范围</h2>
        <p>
          仅成功领取任务的一名非本人审核员（MODERATOR 或
          ADMIN）可读取必要版本内容和本次选中材料。其他管理员、队长和队友不会因此获得权限；后来上传不会加入本次清单。
        </p>
        <p>
          结案前可撤回，撤回阻止后续访问，但不能收回已发送的内容或已下载副本。结论仅针对本次版本与目标，原文件和申请历史保留。
        </p>
        <p>同版同目标已通过时不能重复申请；驳回后须重新选择材料并明确授权，产生新申请。</p>
        <fieldset
          class="resume-link-options"
          :disabled="
            command.state.busy ||
            command.state.uncertain ||
            command.state.blocked ||
            command.state.done
          "
        >
          <label for="review-purpose">申请目标</label
          ><select id="review-purpose" v-model="award" class="native-control">
            <option value="">本经历版本</option>
            <option v-for="a in data.awards" :key="a.awardId" :value="a.awardId">
              奖项：{{ a.name }}
            </option>
          </select>
          <p v-if="!available.length">该目标暂无可选择材料，请先上传同用途材料。</p>
          <label v-for="(f, i) in available" :key="f.id" class="resume-link-option"
            ><input v-model="selected" type="checkbox" :value="f.id" /><span
              >材料 {{ i + 1 }} · {{ evidenceTypes[f.mediaType] }} · {{ f.byteSize }} 字节</span
            ></label
          >
        </fieldset>
        <ReviewWriteControls
          :command="command"
          @confirm="command.state.confirmed = $event"
          label="提交材料审核申请"
          confirmation="我明确授权本次所选版本、目标及材料供领取任务的审核员审阅（EVIDENCE_REVIEW_V1）"
          :disabled="!selected.length"
          @perform="submit"
        />
        <RouterLink
          v-if="result"
          :to="`/account/experiences/${id}/revisions/${v}/evidence-reviews/${result}`"
          class="text-link"
          >查看本次申请当前状态</RouterLink
        >
        <h2 class="resume-link-heading">申请历史</h2>
        <p v-if="!data.list.items.length">该版本暂无审核申请。</p>
        <ol class="resume-history">
          <li v-for="r in data.list.items" :key="r.id">
            <p>
              {{ r.awardId ? '奖项目标' : '整条经历' }} · {{ reviewStatusLabels[r.status] }} ·
              申请状态版本 {{ r.requestVersion }}
            </p>
            <p>{{ new Date(r.consentedAt).toLocaleString('zh-CN') }}</p>
            <RouterLink
              :to="`/account/experiences/${id}/revisions/${v}/evidence-reviews/${r.id}`"
              class="text-link"
              >查看申请、结论与授权状态</RouterLink
            >
          </li>
        </ol>
        <div class="resume-pagination">
          <ElButton
            :disabled="
              page <= 1 ||
              loading ||
              command.state.busy ||
              !!selected.length ||
              command.state.uncertain
            "
            @click="page--"
            >上一页</ElButton
          ><span>第 {{ page }} 页</span
          ><ElButton
            :disabled="
              page * 20 >= data.list.total ||
              loading ||
              command.state.busy ||
              !!selected.length ||
              command.state.uncertain
            "
            @click="page++"
            >下一页</ElButton
          >
        </div>
      </section></ReadState
    >
  </div>
</template>
<style scoped>
select {
  width: 100%;
  min-width: 0;
  max-width: 680px;
  padding: 12px;
  font: inherit;
}
</style>
