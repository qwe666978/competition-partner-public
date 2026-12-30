<script setup lang="ts">
import { ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { ElButton } from 'element-plus'
import { teamApi } from './api'
import { usePageRead } from '../competition/moderation/usePageRead'
import ReadState from '../competition/moderation/ReadState.vue'
import { formatTime } from '../competition/moderation/actionKeys'
const page = ref(1)
const { session, data, loading, error, status, reload, retry } = usePageRead(
  () => teamApi.list(page.value),
  { private: true, key: () => page.value },
)
watch([() => session.user?.id, () => session.authGeneration], () => {
  page.value = 1
})
</script>
<template>
  <div class="page-container account-page moderation-page">
    <div class="page-title-row">
      <div>
        <h1>我的团队</h1>
        <RouterLink
          v-if="data?.items.length"
          to="/competitions?teamCreatable=true"
          class="text-link"
          >发布招募 · 选择可建队赛事</RouterLink
        >
        <p>
          展示本人担任队长的管理记录及解散历史。已审招募按实时条件公开，站内组队不等于官方报名。
        </p>
      </div>
      <ElButton @click="reload">刷新团队列表</ElButton>
    </div>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="retry"
      ><section class="form-card">
        <template v-if="!data?.items.length"
          ><h2>还没有团队记录</h2>
          <p>先查看已审团队赛及资格说明，再创建私有团队。个人赛无需建队。</p>
          <RouterLink to="/competitions?teamCreatable=true" class="button-link primary"
            >选择可建队赛事</RouterLink
          ></template
        >
        <ol v-else class="team-list">
          <li v-for="team in data.items" :key="team.id">
            <h2>
              <RouterLink :to="`/account/teams/${team.id}`">{{ team.name }}</RouterLink>
            </h2>
            <p>
              {{
                team.lifecycle === 'ACTIVE'
                  ? '有效团队'
                  : team.lifecycle === 'COMPLETED'
                    ? '队长已标记站内合作完成'
                    : team.lifecycle === 'DISSOLVED'
                      ? '已解散 · 历史保留'
                      : '状态待确认'
              }}
              · {{ team.memberCount }}/{{ team.capacity }}人（含队长）
            </p>
            <p>创建于 {{ formatTime(team.createdAt) }}</p>
          </li>
        </ol>
        <div v-if="data && (data.page > 1 || data.total > data.size)" class="draft-pagination">
          <ElButton :disabled="page <= 1" @click="page--">上一页</ElButton
          ><span>第{{ data.page }}页 · 共{{ data.total }}条</span
          ><ElButton :disabled="page * data.size >= data.total" @click="page++">下一页</ElButton>
        </div>
      </section></ReadState
    >
  </div>
</template>
<style scoped>
.team-list {
  padding-left: 24px;
}
.team-list li {
  padding: 12px 0;
  overflow-wrap: anywhere;
}
.team-list h2 {
  margin-bottom: 4px;
}
</style>
