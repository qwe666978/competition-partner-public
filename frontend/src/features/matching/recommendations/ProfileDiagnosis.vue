<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink } from 'vue-router'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { type Area, areas } from '../setup/links'
import { readChecks, type Check } from '../setup/readiness'

const props = defineProps<{ area: Area }>()
const { session, loading, error, status, data, retry, reload } = usePageRead(
  () => readChecks(props.area),
  { private: true, key: () => props.area },
)
// 只指向本人能核对的项目。资料未使用不说明未填写，更不能推断对方的选择。
function action(row: Check) {
  if (row.code === 'UNAVAILABLE' || row.use === null) return { text: '暂时无法读取' }
  if (row.code === 'NONE' || row.code === 'NO_VENUE') return { text: '已明确表达意愿，可保持现状' }
  if (row.code === 'SELECT_REGION' || row.code === 'CHECK_REGION')
    return { text: '先核对区服', link: '/account/game-regions' }
  if (['CHECK', 'SEE_SAVED', 'PARTIAL', 'PARTIAL_DECLARATION'].includes(row.code))
    return { text: '核对已保存项', link: row.edit }
  if (['EMPTY', 'UNDECLARED'].includes(row.code)) return { text: '按需填写', link: row.edit }
  if (row.prerequisite) return { text: '核对前置授权', link: row.prerequisite }
  if (!row.use) return { text: '查看使用授权', link: row.authorize }
  return null
}
const suggestions = computed(() =>
  (data.value ?? []).map((row) => ({ row, action: action(row) })).filter((x) => x.action),
)
</script>
<template>
  <section :aria-label="areas[area] + '推荐诊断'" class="profile-diagnosis">
    <ReadState
      :loading="loading"
      :error="error"
      :status="status"
      :login="!session.user"
      @retry="retry"
    />
    <template v-if="session.user && data && !loading && !error">
      <div class="diagnosis-heading">
        <strong>{{ areas[area] }} · 本人资料核对</strong>
        <button type="button" @click="reload">重新检查</button>
      </div>
      <p>
        以下状态只供本人排查。具体岗位还受空缺、成员关系、双方要求和有效期影响。授权由你决定，不保证获得推荐。
      </p>
      <ul v-if="suggestions.length">
        <li v-for="{ row, action: next } in suggestions" :key="row.title">
          <span>{{ row.title }}</span>
          <span>{{ row.state }}<template v-if="row.use === false"> · 未授权</template></span>
          <RouterLink
            v-if="next?.link"
            :to="next.link"
            :aria-label="row.title + ' · ' + next.text"
            >{{ next.text }}</RouterLink
          >
          <small v-else>{{ next?.text }}</small>
        </li>
      </ul>
      <p v-else role="status">
        当前已保存的资料和使用授权暂未发现缺项。建议核对目标岗位的要求，或放宽筛选范围。
      </p>
      <RouterLink :to="'/account/matching-setup?area=' + area">查看完整资料与授权</RouterLink>
    </template>
  </section>
</template>
<style scoped>
.profile-diagnosis {
  padding: 18px 20px;
  background: #f6f8ff;
  border-radius: 10px;
  margin: 12px 0 18px;
}
.diagnosis-heading,
li {
  display: flex;
  align-items: baseline;
  gap: 16px;
}
.diagnosis-heading {
  justify-content: space-between;
}
ul {
  list-style: none;
  padding: 0;
}
li {
  border-top: 1px solid #dee4f0;
  padding: 10px 0;
}
li > :first-child {
  min-width: 112px;
  font-weight: 600;
}
li > :last-child {
  margin-left: auto;
}
p,
li > :nth-child(2),
small {
  color: var(--muted);
  font-size: 14px;
}
button,
a {
  color: var(--brand);
  font: inherit;
  font-weight: 500;
}
button {
  background: none;
  cursor: pointer;
  border: 0;
  padding: 0;
}
</style>
