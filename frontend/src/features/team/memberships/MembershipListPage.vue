<script setup lang="ts">
import { ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { ElButton } from 'element-plus'
import { membershipApi, membershipLabel } from './api'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { formatTime } from '../../competition/moderation/actionKeys'
import '../team.css'
const page = ref(1)
const { session, data, loading, error, status, reload, retry } = usePageRead(
  () => membershipApi.list(page.value),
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
        <h1>我的成员关系</h1>
        <p>查看在队记录与离队历史。站内成员关系不代表官方报名或参赛证明。</p>
      </div>
      <div class="resume-settings">
        <RouterLink v-if="session.user" to="/account/reviews" class="button-link primary small"
          >合作评价</RouterLink
        >
        <ElButton :disabled="loading" @click="reload">刷新成员记录</ElButton>
      </div>
    </div>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="retry"
    >
      <section class="form-card membership-content">
        <template v-if="!data?.items.length"
          ><h2>还没有成员记录</h2>
          <p>可先浏览已审招募，申请通过后会在这里留下记录。队长创建团队也会计入成员。</p>
          <RouterLink to="/teams" class="button-link primary">寻找队伍</RouterLink></template
        >
        <ol v-else class="membership-list">
          <li v-for="item in data.items" :key="item.membershipId">
            <h2>
              <RouterLink :to="`/account/team-memberships/${item.membershipId}`"
                >团队 #{{ item.teamId }} · {{ membershipLabel(item.state) }}</RouterLink
              >
            </h2>
            <p>
              入队时{{ item.roleSnapshot === 'CAPTAIN' ? '担任队长' : '担任成员' }} ·
              {{ formatTime(item.joinedAt) }}
            </p>
            <p v-if="item.leftAt">离队于 {{ formatTime(item.leftAt) }}，原记录保留。</p>
          </li>
        </ol>
        <div v-if="data && (data.page > 1 || data.total > data.size)" class="submission-pagination">
          <ElButton :disabled="page <= 1 || loading" @click="page--">上一页</ElButton
          ><span>第{{ data.page }}页 · 共{{ data.total }}条</span
          ><ElButton :disabled="page * data.size >= data.total || loading" @click="page++"
            >下一页</ElButton
          >
        </div>
      </section>
    </ReadState>
  </div>
</template>
