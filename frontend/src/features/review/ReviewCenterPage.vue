<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { ElButton } from 'element-plus'
import { partnersApi } from './partners-api'
import ReviewActions from './ReviewActions.vue'
import ReadState from '../competition/moderation/ReadState.vue'
import { usePageRead } from '../competition/moderation/usePageRead'
import '../resume/resume.css'

const page = ref(1),
  index = ref(0),
  busy = ref(false)
const { data, session, loading, error, status, retry } = usePageRead(
  () => partnersApi.directory(page.value),
  { private: true, key: () => page.value },
)
const selected = computed(() => data.value?.items[index.value])
watch([() => session.user?.id, () => session.authGeneration], () => {
  page.value = 1
})
watch(data, () => {
  index.value = 0
  busy.value = false
})
</script>
<template>
  <div class="page-container account-page resume-page">
    <div class="page-title-row">
      <div>
        <h1>合作评价</h1>
        <p>这里列出与你有过共同在队时间的伙伴。能否评价，以每次核对的结果为准。</p>
      </div>
      <RouterLink to="/account/team-memberships" class="text-link">查看成员记录 →</RouterLink>
    </div>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="retry"
    >
      <section v-if="data && !data.items.length" class="form-card empty-state">
        <h2>{{ page === 1 ? '还没有共同在队的伙伴' : '本页没有合作记录' }}</h2>
        <p>共同在队累计满 168 小时后，还需要有符合条件的合作结束时间。</p>
        <ElButton v-if="page > 1" @click="page--">上一页</ElButton>
        <RouterLink v-else to="/competitions" class="button-link primary small"
          >浏览赛事</RouterLink
        >
      </section>
      <div v-else-if="data && selected" class="review-center">
        <section class="form-card partners">
          <h2>
            合作对象 <small>共 {{ data.total }} 组</small>
          </h2>
          <button
            v-for="(pair, i) in data.items"
            :key="pair.teamId + ':' + pair.userId"
            type="button"
            :aria-pressed="index === i"
            :disabled="busy"
            @click="index = i"
          >
            <span>团队 #{{ pair.teamId }}</span
            ><strong>合作对象 #{{ pair.userId }}</strong>
          </button>
          <div v-if="data.total > data.size || page > 1" class="resume-pagination">
            <ElButton :disabled="busy || page === 1" @click="page--">上一页</ElButton>
            <span>{{ page }}</span>
            <ElButton :disabled="busy || page * data.size >= data.total" @click="page++"
              >下一页</ElButton
            >
          </div>
        </section>
        <ReviewActions
          :key="selected.teamId + ':' + selected.userId"
          :pair="selected"
          @busy="busy = $event"
        />
      </div>
    </ReadState>
  </div>
</template>
<style scoped>
.review-center {
  display: grid;
  grid-template-columns: minmax(284px, 29%) minmax(0, 1fr);
  gap: 24px;
  align-items: start;
}
.partners {
  padding: 24px;
}
.partners h2 {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  font-size: 1.15rem;
  margin: 0 0 16px;
}
.partners small {
  font-size: 0.84rem;
  color: #52617a;
  font-weight: 400;
}
.partners button:not(.el-button) {
  display: grid;
  gap: 5px;
  text-align: left;
  font: inherit;
  color: var(--ink);
  padding: 15px;
  border: 1px solid transparent;
  background: transparent;
  border-radius: 9px;
  width: 100%;
  cursor: pointer;
  overflow-wrap: anywhere;
}
.partners button:not(.el-button):hover {
  background: #f6f8ff;
}
.partners button[aria-pressed='true'] {
  border-color: #c2cdfa;
  background: #eef2ff;
  color: var(--brand);
}
.partners button:disabled {
  cursor: wait;
}
.partners button span {
  font-size: 0.88rem;
  color: #52617a;
}
.partners .resume-pagination {
  gap: 8px;
}
</style>
