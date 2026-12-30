<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { recruitmentApi } from '../recruitment/api'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import '../team.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const { data, loading, error, status, session, retry } = usePageRead(
  () => recruitmentApi.read(id.value),
  { private: true, key: () => id.value },
)
const rows = computed(() => [
  ...(data.value?.positions ?? []),
  ...(data.value?.omittedPositions ?? []),
])
const valid = computed(
  () =>
    data.value?.team.id === id.value &&
    new Set(rows.value.map((p) => p.code)).size === rows.value.length &&
    rows.value.every(
      (p) =>
        /^[A-Za-z0-9_-]{1,40}$/.test(p.code) && typeof p.title === 'string' && !!p.title.trim(),
    ),
)
</script>
<template>
  <div class="page-container account-page">
    <div class="breadcrumb">
      <RouterLink :to="`/account/teams/${id}`">团队详情</RouterLink><span>/</span
      ><span>岗位体育水平</span>
    </div>
    <h1>岗位体育水平</h1>
    <p>选择一个岗位编辑。更换团队项目之前，请逐项清空旧水平要求；省略岗位也可清空。</p>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="retry"
    >
      <section v-if="data" class="form-card team-content">
        <h2>{{ data.team.name }}</h2>
        <p v-if="!valid" role="alert">岗位清单无法核对，请重新读取。</p>
        <p v-else-if="!rows.length" role="status">尚无岗位，请先在招募工作稿中设置岗位。</p>
        <ul v-else>
          <li v-for="p in rows" :key="p.code">
            <RouterLink
              :to="`/account/teams/${id}/position-sport-level/${encodeURIComponent(p.code)}${route.query.from === 'publish' ? '?from=publish' : ''}`"
              >{{ p.title }} · {{ p.code }}</RouterLink
            ><span v-if="data.omittedPositions?.some((o) => o.code === p.code)"
              >（已省略，仅可清空）</span
            >
          </li>
        </ul>
        <p>这里只编辑私有声明，不查询个人自评水平，也不证明体育匹配已完成。</p>
      </section>
    </ReadState>
  </div>
</template>
