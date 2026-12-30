<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { experienceApi } from './api'
import { domains } from './model'
import { usePageRead } from '../competition/moderation/usePageRead'
import ReadState from '../competition/moderation/ReadState.vue'
import './resume.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? '')),
  page = ref(1)
const { session, data, loading, error, status, retry } = usePageRead(
  () => experienceApi.history(id.value, page.value),
  { private: true, key: () => `${id.value}:${page.value}` },
)
watch([id, () => session.user?.id, () => session.authGeneration], () => (page.value = 1))
</script>
<template>
  <div class="page-container account-page resume-page">
    <div class="breadcrumb">
      <RouterLink :to="`/account/experiences/${id}`">经历详情</RouterLink><span>/</span
      ><span>历史版本</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>经历历史版本</h1>
        <p>仅自己可见 · 用户自述 · 版本数量不是经历数量，也不是官方认证。</p>
      </div>
    </div>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="retry"
      ><section v-if="data" class="form-card resume-content">
        <p>共 {{ data.total }} 个版本，按版本从新到旧排列。</p>
        <p v-if="!data.items.length">本页暂无历史版本，请返回上一页。</p>
        <ol class="resume-history">
          <li v-for="r in data.items" :key="r.version">
            <article>
              <h2>第 {{ r.version }} 版 · {{ r.title }}</h2>
              <p>
                记录时间：{{ new Date(r.recordedAt).toLocaleString('zh-CN', { hour12: false }) }}
              </p>
              <dl class="resume-details">
                <dt>竞赛领域</dt>
                <dd>{{ domains[r.categoryCode as keyof typeof domains] }}</dd>
                <dt>起止日期</dt>
                <dd>{{ r.startDate ?? '未填写' }} 至 {{ r.endDate ?? '未填写' }}</dd>
                <dt>角色</dt>
                <dd class="resume-text">{{ r.roleText || '未填写' }}</dd>
                <dt>成果</dt>
                <dd class="resume-text">{{ r.resultText || '未填写' }}</dd>
              </dl>
              <p>用户自述 · 未核验</p>
              <RouterLink
                :to="`/account/experiences/${id}/revisions/${r.version}/evidence`"
                class="text-link"
                >查看或上传第 {{ r.version }} 版私有材料</RouterLink
              >
              <RouterLink
                :to="`/account/experiences/${id}/history/${r.version}/awards`"
                class="text-link"
                >查看第 {{ r.version }} 版奖项</RouterLink
              >
              <RouterLink
                :to="`/account/experiences/${id}/history/${r.version}/event-link`"
                class="resume-back text-link"
                >查看第 {{ r.version }} 版赛事引用</RouterLink
              >
              <RouterLink
                :to="`/account/experiences/${id}/history/${r.version}/team-link`"
                class="text-link"
                >查看第 {{ r.version }} 版团队关联</RouterLink
              >
            </article>
          </li>
        </ol>
        <div class="resume-pagination">
          <ElButton :disabled="page <= 1 || loading" @click="page--">上一页</ElButton
          ><span>第 {{ page }} 页</span
          ><ElButton :disabled="page * data.size >= data.total || loading" @click="page++"
            >下一页</ElButton
          >
        </div>
      </section></ReadState
    >
  </div>
</template>
