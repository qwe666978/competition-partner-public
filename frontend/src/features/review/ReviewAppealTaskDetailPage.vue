<script setup lang="ts">
import AssignedNotes from './AssignedNotes.vue'
import { computed, ref } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { appealAccessApi } from './appeal-access-api'
import { dimensions, scoreLabels } from './private-api'
import { usePageRead } from '../competition/moderation/usePageRead'
import ReadState from '../competition/moderation/ReadState.vue'
import { formatTime } from '../competition/moderation/actionKeys'
import '../resume/resume.css'
const showNotes = ref(false)
const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const read = usePageRead(() => appealAccessApi.detail(id.value), {
  private: true,
  reviewer: true,
  key: () => id.value,
})
const { session, data, loading, error, status, reviewer } = read
async function reload() {
  data.value = null
  await read.reload()
}
</script>
<template>
  <div class="page-container account-page resume-page">
    <h1>申诉审核内容</h1>
    <p>本页只供当前获授权且已领取的独立审核员查看。结案须另行明确提交，不提供附件入口。</p>
    <p>重新读取会再次检查授权。撤权后停止后续读取，已经获准返回的内容无法收回；请勿另作他用。</p>
    <ElButton :disabled="loading" @click="reload">重新核对访问权限</ElButton>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      :forbidden="!!session.user && !reviewer"
      @retry="session.user ? reload() : read.retry()"
    >
      <section v-if="data" class="form-card resume-content">
        <h2>任务 {{ data.task.id }}</h2>
        <p>提交于 {{ formatTime(data.task.submittedAt) }} · 已领取，尚无处理结论</p>
        <h2>申诉理由</h2>
        <p class="appeal-reason">{{ data.reason }}</p>
        <ElButton @click="showNotes = !showNotes"
          >{{ showNotes ? '收起' : '读取' }}获授权的补充说明</ElButton
        >
        <AssignedNotes v-if="showNotes" :id="id" />
        <h2>该方向的五维</h2>
        <dl class="resume-details">
          <template v-for="k in dimensions" :key="k"
            ><dt>{{ scoreLabels[k] }}</dt>
            <dd>{{ data.scores[k] }} 分</dd></template
          >
        </dl>
        <h2>最少成员资格事实</h2>
        <p>
          已保存同队成员历史；按 P10_V1
          达到168小时合作交集阈值。此处不展示成员身份或具体加入退出时间。
        </p>
        <p>{{ data.notice }}</p>
        <p>不包含作者私有事实说明、材料、履历或联系方式。</p>
        <RouterLink :to="`/admin/review-appeal-tasks/${id}/decision`" class="text-link"
          >填写结案结果</RouterLink
        >
      </section>
    </ReadState>
    <nav class="resume-link-nav">
      <p>无法读取时可能已结案、撤权或失去访问条件，不据此推断具体原因。</p>
      <RouterLink to="/admin/review-appeal-tasks" class="text-link">返回申诉审核任务</RouterLink>
    </nav>
  </div>
</template>
<style scoped>
h2 {
  overflow-wrap: anywhere;
}
.appeal-reason {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
</style>
