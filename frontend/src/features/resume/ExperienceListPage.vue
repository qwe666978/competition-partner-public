<script setup lang="ts">
import { ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { ElButton } from 'element-plus'
import { experienceApi } from './api'
import ExperienceStatus from './ExperienceStatus.vue'
import { readOwnerStatuses } from './owner-status'
import { domains } from './model'
import ResumeOverview from './ResumeOverview.vue'
import { readOverview } from './overview'
import { usePageRead } from '../competition/moderation/usePageRead'
import ReadState from '../competition/moderation/ReadState.vue'
import './resume.css'
const page = ref(1)
const { session, data, loading, error, status, retry } = usePageRead(
  async () => {
    const result = await experienceApi.list(page.value)
    const [statuses, overview] = await Promise.all([
      readOwnerStatuses(result.items),
      readOverview(result.total),
    ])
    return { ...result, statuses, overview }
  },
  { private: true, key: () => page.value },
)
watch([() => session.user?.id, () => session.authGeneration], () => {
  page.value = 1
})
</script>
<template>
  <div class="page-container account-page resume-page">
    <div class="page-title-row">
      <div>
        <h1>我的私有经历</h1>
        <p>
          点击经历标题管理奖项、关联和发布。新增经历默认私有。公开时只展示你确认的版本和字段，证明文件始终保密。
        </p>
      </div>
      <RouterLink
        v-if="session.user && !error"
        to="/account/experiences/new"
        class="button-link primary small"
        >新增私有经历</RouterLink
      >
    </div>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="retry"
    >
      <div v-if="data" class="workspace" :class="{ single: !data.total }">
        <section class="form-card timeline">
          <div class="timeline-head">
            <h2>经历时间线</h2>
            <RouterLink to="/account/experience-matching-settings" class="text-link"
              >经验状态与匹配授权</RouterLink
            >
          </div>
          <template v-if="data.items.length"
            ><p>
              共 {{ data.total }} 条 · 按记录时间从新到旧排列。材料状态仅指整条经历，奖项单独审核。
            </p>
            <p v-if="!data.statuses" role="status">
              公开与材料状态暂未核对。<button class="text-link" @click="retry">重新读取</button>
            </p>
            <ul class="resume-list">
              <li v-for="item in data.items" :key="item.id">
                <div>
                  <div class="timeline-date">
                    <time :datetime="item.createdAt"
                      >{{
                        new Date(item.createdAt).toLocaleDateString('zh-CN', {
                          year: 'numeric',
                          month: 'long',
                          day: 'numeric',
                        })
                      }}
                      记录</time
                    >
                    <span>第 {{ item.version }} 版</span>
                  </div>
                  <h3>
                    <RouterLink :to="`/account/experiences/${item.id}`" class="resume-title">{{
                      item.title
                    }}</RouterLink>
                  </h3>
                  <p>
                    {{ domains[item.categoryCode as keyof typeof domains]
                    }}<span v-if="item.roleText"> · {{ item.roleText }}</span>
                    <span v-if="item.startDate || item.endDate">
                      · {{ item.startDate || '开始日期未填' }} 至
                      {{ item.endDate || '结束日期未填' }}</span
                    >
                  </p>
                  <ExperienceStatus v-if="data.statuses" :status="data.statuses.get(item.id)!" />
                  <div class="timeline-actions">
                    <RouterLink :to="`/account/experiences/${item.id}/edit`" class="text-link"
                      >编辑经历</RouterLink
                    >
                    <RouterLink
                      :to="`/account/experiences/${item.id}/revisions/${item.version}/evidence`"
                      class="text-link"
                      >证明材料</RouterLink
                    >
                  </div>
                </div>
              </li>
            </ul></template
          >
          <div v-else class="empty-state">
            <h2>{{ page === 1 ? '还没有自填经历' : '本页暂无经历' }}</h2>
            <p>列表为空不表示你没有参赛经验。你可以先记录一条经历。</p>
          </div>
          <div v-if="data.total > data.size || page > 1" class="resume-pagination">
            <ElButton :disabled="page <= 1 || loading" @click="page--">上一页</ElButton
            ><span>第 {{ page }} 页</span
            ><ElButton :disabled="page * data.size >= data.total || loading" @click="page++"
              >下一页</ElButton
            >
          </div>
        </section>
        <ResumeOverview v-if="data.overview" :overview="data.overview" :total="data.total" />
        <aside v-else-if="data.total" class="form-card" role="status">
          概览暂未核对。<button class="text-link" @click="retry">重新读取履历</button>
        </aside>
      </div>
    </ReadState>
  </div>
</template>
<style scoped>
.workspace {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(290px, 30%);
  gap: 24px;
  align-items: start;
}
.workspace.single {
  grid-template-columns: 1fr;
}
.timeline.form-card {
  padding: 28px 32px;
  min-width: 0;
}
.timeline-head {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  gap: 18px;
  flex-wrap: wrap;
}
.timeline-head h2 {
  margin: 0;
  font-size: 1.28rem;
}
.timeline > p,
.timeline-date,
.timeline li p {
  color: #52617a;
  font-size: 0.92rem;
  line-height: 1.7;
  margin: 8px 0;
}
.timeline .resume-list {
  margin: 28px 0 0;
}
.timeline .resume-list li {
  padding: 0 0 30px 25px;
  position: relative;
  border: 0;
  align-items: start;
  overflow-wrap: anywhere;
}
.timeline .resume-list li:last-child {
  padding-bottom: 0;
}
.timeline li:not(:last-child)::before {
  content: '';
  position: absolute;
  top: 13px;
  bottom: -13px;
  left: 5px;
  width: 2px;
  background: #e2e8f6;
}
.timeline li::after {
  content: '';
  position: absolute;
  top: 7px;
  left: 0;
  width: 12px;
  height: 12px;
  background: #fff;
  border: 3px solid var(--brand);
  border-radius: 50%;
  box-sizing: border-box;
}
.timeline-date {
  display: flex;
  gap: 16px;
  margin: 0;
  font-variant-numeric: tabular-nums;
}
.timeline h3 {
  margin: 6px 0 0;
  color: var(--ink);
}
.timeline h3 a:hover {
  color: var(--brand);
  text-decoration: underline;
}
.timeline .experience-status {
  margin: 0;
  font-size: 0.875rem;
}
.timeline-actions {
  display: flex;
  gap: 8px 20px;
  flex-wrap: wrap;
  margin-top: 16px;
  font-size: 0.93rem;
}
</style>
