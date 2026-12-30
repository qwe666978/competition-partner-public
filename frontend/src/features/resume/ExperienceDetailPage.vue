<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { experienceApi } from './api'
import ExperienceStatus from './ExperienceStatus.vue'
import { readOwnerStatuses } from './owner-status'
import { domains } from './model'
import { usePageRead } from '../competition/moderation/usePageRead'
import ReadState from '../competition/moderation/ReadState.vue'
import './resume.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const { session, data, loading, error, status, retry } = usePageRead(
  async () => {
    const item = await experienceApi.detail(id.value)
    const statuses = await readOwnerStatuses([item])
    return { ...item, ownerStatus: statuses?.get(item.id) }
  },
  { private: true, key: () => id.value },
)
</script>
<template>
  <div class="page-container account-page resume-page">
    <div class="breadcrumb">
      <RouterLink to="/account/experiences">我的私有经历</RouterLink><span>/</span
      ><span>经历详情</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>经历详情</h1>
        <p v-if="data && !loading && !error">用户自述 · 第 {{ data.version }} 版</p>
      </div>
    </div>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="retry"
      ><article v-if="data" class="form-card resume-content">
        <h2 class="resume-title">{{ data.title }}</h2>
        <p v-if="data.ownerStatus"><ExperienceStatus :status="data.ownerStatus" /></p>
        <p v-else role="status">
          公开与材料状态暂未核对。<button class="text-link" @click="retry">重新读取</button>
        </p>
        <nav class="action-rows" aria-label="经历管理">
          <div>
            <strong>奖项与来源</strong>
            <RouterLink :to="`/account/experiences/${id}/awards`">私有奖项</RouterLink>
            <RouterLink :to="`/account/experiences/${id}/event-link`">赛事引用</RouterLink>
            <RouterLink :to="`/account/experiences/${id}/team-link`">团队关联</RouterLink>
          </div>
          <div>
            <strong>证明材料</strong>
            <RouterLink :to="`/account/experiences/${id}/revisions/${data.version}/evidence`"
              >查看与上传</RouterLink
            >
            <RouterLink
              :to="`/account/experiences/${id}/revisions/${data.version}/evidence-reviews`"
              >审核申请与记录</RouterLink
            >
          </div>
          <div>
            <strong>公开与授权</strong>
            <RouterLink :to="`/account/experiences/${id}/publication`">设置与私有预览</RouterLink>
            <RouterLink :to="`/account/experiences/${id}/publish`">发布与撤回</RouterLink>
          </div>
        </nav>

        <dl class="resume-details">
          <dt>竞赛领域</dt>
          <dd>{{ domains[data.categoryCode as keyof typeof domains] }}</dd>
          <dt>起止日期</dt>
          <dd>{{ data.startDate ?? '未填写' }} 至 {{ data.endDate ?? '未填写' }}</dd>
          <dt>角色</dt>
          <dd class="resume-text">{{ data.roleText || '未填写' }}</dd>
          <dt>成果</dt>
          <dd class="resume-text">{{ data.resultText || '未填写' }}</dd>
        </dl>
        <p>材料状态只对应本版整条经历，奖项另行审核。平台审核不代表主办方确认参赛或获奖。</p>
        <RouterLink :to="`/account/experiences/${id}/edit`" class="button-link primary"
          >修改私有经历</RouterLink
        ><RouterLink :to="`/account/experiences/${id}/history`" class="resume-back text-link"
          >查看历史版本</RouterLink
        >
      </article></ReadState
    >
  </div>
</template>
