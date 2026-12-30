<script setup lang="ts">
import { registrationText } from './participation'
import EventProgressNotice from '../progress/EventProgressNotice.vue'
import { ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { ElButton } from 'element-plus'
import { errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { usePageRead } from '../moderation/usePageRead'
import ReadState from '../moderation/ReadState.vue'
import { formatTime } from '../moderation/actionKeys'
import { discoveryApi } from './api'
const page = ref(1),
  busy = ref(''),
  feedback = ref('')
const { session, data, loading, error, status, capture, current, reload } = usePageRead(
  () => discoveryApi.favorites(page.value),
  { private: true, key: () => page.value },
)
watch([() => session.user?.id, () => session.authGeneration, page], () => {
  busy.value = ''
  feedback.value = ''
})
async function remove(id: string) {
  if (busy.value) return
  const snapshot = capture()
  busy.value = id
  feedback.value = ''
  try {
    await discoveryApi.setFavorite(id, false)
    if (!current(snapshot)) return
    if (data.value?.items.length === 1 && page.value > 1) page.value--
    else await reload()
  } catch (cause) {
    if (current(snapshot)) feedback.value = errorMessage(cause)
  } finally {
    if (current(snapshot)) busy.value = ''
  }
}
</script>
<template>
  <div class="page-container account-page moderation-page">
    <div class="page-title-row">
      <div>
        <span class="eyebrow">仅本人可见</span>
        <h1>我的收藏</h1>
        <p>收藏不代表报名或入队。暂停公开的赛事只保留取消入口，不展示历史内容。</p>
      </div>
      <RouterLink to="/competitions" class="text-link">发现赛事</RouterLink>
    </div>
    <ReadState
      :loading="loading || !session.initialized || session.loading"
      :error="error"
      :status="status"
      :login="!session.user && session.initialized"
      @retry="reload"
    >
      <section class="form-card">
        <FeedbackAlert :message="feedback" />
        <div v-if="!data?.items.length" class="empty-state">
          <h2>暂无收藏</h2>
          <p>可在已审赛事详情中收藏感兴趣的赛事。</p>
        </div>
        <ul v-else class="favorite-list">
          <li v-for="item in data.items" :key="item.id">
            <div v-if="item.available && item.competition">
              <h2>
                <RouterLink :to="`/competitions/${item.id}`">{{
                  item.competition.title
                }}</RouterLink>
                <span v-if="item.competition.teamCreationStatus === 'AVAILABLE'" class="team-ready"
                  >可建队</span
                >
              </h2>
              <p>{{ item.competition.seriesName }} · {{ item.competition.editionName }}</p>
              <EventProgressNotice :value="item.competition.eventProgress" />
              <p>
                {{
                  registrationText(
                    item.competition.registrationStatus,
                    item.competition.registrationOpensAt,
                    item.competition.registrationClosesAt,
                  )
                }}
                <template v-if="item.competition.registrationClosesAt">
                  · 截止于 {{ formatTime(item.competition.registrationClosesAt) }}
                </template>
              </p>
            </div>
            <div v-else>
              <h2>赛事暂不可查看</h2>
              <p>该收藏当前没有可公开内容，恢复公开后将显示新已审版本。</p>
            </div>
            <small>收藏于 {{ formatTime(item.favoritedAt) }}</small>
            <ElButton :loading="busy === item.id" :disabled="!!busy" @click="remove(item.id)"
              >取消收藏</ElButton
            >
          </li>
        </ul>
        <div v-if="data && (data.page > 1 || data.total > data.size)" class="draft-pagination">
          <ElButton :disabled="page <= 1 || !!busy" @click="page--">上一页</ElButton
          ><span>第{{ data.page }}页 · 共{{ data.total }}条</span
          ><ElButton :disabled="data.page * data.size >= data.total || !!busy" @click="page++"
            >下一页</ElButton
          >
        </div>
      </section>
    </ReadState>
  </div>
</template>
