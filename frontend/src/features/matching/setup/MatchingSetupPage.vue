<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import ReadState from '../../competition/moderation/ReadState.vue'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { esportsEnabled } from '../../release/features'
import { allowedArea, areas } from './links'
import { readChecks } from './readiness'
import '../../../styles/workspace.css'

const route = useRoute()
const area = computed(() => allowedArea(route.query.area))
const tabs = computed(() =>
  Object.entries(areas).filter(([key]) => key !== 'esports' || esportsEnabled.value),
)
const recommendations = computed(() => {
  const categoryCode = area.value === 'general' ? undefined : area.value.toUpperCase()
  return { path: '/account/recommendations', query: { categoryCode } }
})
const { session, data, loading, error, status, retry, reload } = usePageRead(
  () => readChecks(area.value),
  { private: true, key: () => area.value },
)
const incomplete = computed(() =>
  data.value?.some((row) => row.state === '读取失败' || row.use === null),
)
// 资料与授权可能共用表单，也可能分别设置。只合并相邻的相同入口，不合并任何状态。
const checks = computed(() => {
  const rows = data.value ?? []
  function span(index: number, key: 'edit' | 'authorize' | 'prerequisite') {
    const path = rows[index]?.[key]
    if (!path || path === rows[index - 1]?.[key]) return 0
    let length = 1
    while (rows[index + length]?.[key] === path) length++
    return length
  }
  return rows.map((row, index) => ({
    ...row,
    editSpan: span(index, 'edit'),
    grantSpan: span(index, 'authorize'),
    separate: area.value !== 'esports' && row.edit !== row.authorize,
    showBase: span(index, 'prerequisite') > 0,
  }))
})
</script>

<template>
  <main class="page-container workspace setup">
    <div class="heading">
      <h1>匹配资料与授权</h1>
      <RouterLink v-if="session.user" class="action primary" :to="recommendations"
        >查看岗位推荐</RouterLink
      >
    </div>
    <p>填写资料后，你可以逐项决定是否用于匹配。查看本页不会开启任何授权。</p>
    <nav class="tabs" aria-label="匹配领域">
      <RouterLink
        v-for="[key, name] in tabs"
        :key="key"
        :to="{ path: '/account/matching-setup', query: { area: key } }"
        :aria-current="area === key ? 'page' : undefined"
        >{{ name }}</RouterLink
      >
    </nav>
    <ReadState
      :loading="loading"
      :error="error"
      :status="status"
      :login="!session.user"
      @retry="retry"
    />
    <section
      v-if="session.user && data && !loading && !error"
      :aria-label="areas[area] + '资料检查'"
    >
      <div class="heading check-intro">
        <p v-if="area === 'general'">
          适用于学术知识、科技创新、创新创业和艺术设计。经验按领域分别记录。
        </p>
        <p v-else-if="area === 'sports'">
          先选运动项目，再按项目填写位置和水平。可达场地按城市单独填写。
        </p>
        <p v-else>先选游戏、平台和区服，再填位置和当季段位。电竞用途需单独授权。</p>
        <div class="check-actions">
          <RouterLink v-if="area === 'esports'" to="/account/game-profile?tab=access"
            >电竞推荐授权</RouterLink
          >
          <button type="button" @click="reload">重新检查</button>
        </div>
      </div>
      <p v-if="incomplete" role="status" class="problem">
        部分状态暂时无法读取。可以重试，已有资料和授权不会改变。
      </p>
      <table :aria-label="areas[area] + '匹配资料与使用授权'">
        <thead>
          <tr>
            <th scope="col">资料项</th>
            <th scope="col">填写情况</th>
            <th scope="col">用于匹配</th>
            <th scope="colgroup" colspan="2">操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in checks" :key="row.title">
            <th scope="row">{{ row.title }}</th>
            <td :class="{ problem: row.state.startsWith('需核对') || row.state === '读取失败' }">
              {{ row.state }}
            </td>
            <td :class="{ success: row.use, problem: row.use === null }">
              {{ row.use === null ? '读取失败' : row.use ? '已允许' : '未授权' }}
              <RouterLink
                v-if="row.prerequisite && row.showBase"
                :to="row.prerequisite"
                class="base-link"
                :aria-label="row.title + '前置授权'"
                >查看前置授权</RouterLink
              >
            </td>
            <td
              v-if="row.editSpan"
              :rowspan="row.editSpan"
              :colspan="row.separate ? 1 : 2"
              class="setup-actions"
            >
              <RouterLink
                :to="row.edit"
                :aria-label="'编辑' + row.title + (row.edit === row.authorize ? '与授权' : '')"
              >
                {{ row.edit === row.authorize ? '填写与授权' : '编辑资料' }}
              </RouterLink>
            </td>
            <td v-if="row.separate && row.grantSpan" :rowspan="row.grantSpan" class="setup-actions">
              <RouterLink :to="row.authorize" :aria-label="'管理' + row.title + '授权'"
                >管理授权</RouterLink
              >
            </td>
          </tr>
        </tbody>
      </table>
      <p class="muted note">
        状态仅反映已保存的资料。具体岗位还要核对双方要求、有效期和授权，未授权的资料不会用于匹配。
      </p>
      <aside class="sharing">
        <h2>希望队长找到你？</h2>
        <p>
          允许匹配和允许展示摘要是两个选项。你可以单独设置被发现、接收邀请及允许队长使用的摘要。
        </p>
        <nav class="toolbar" aria-label="推荐给队长的设置">
          <RouterLink to="/account/discovery-settings">被发现设置</RouterLink>
          <RouterLink to="/account/invitation-settings">邀请接收设置</RouterLink>
          <RouterLink v-if="area === 'sports'" to="/account/recommendation-sharing"
            >体育推荐摘要授权</RouterLink
          >
        </nav>
      </aside>
    </section>
  </main>
</template>

<style scoped>
.check-intro {
  margin-bottom: 14px;
}
.check-intro p {
  margin: 0;
}
.setup table {
  background: white;
}
.setup th[scope='row'] {
  background: white;
  font-size: 15px;
  color: var(--ink);
}
.check-actions {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-shrink: 0;
  font-size: 14px;
}
.setup .setup-actions,
.setup thead th:last-child {
  width: 1%;
  white-space: nowrap;
  text-align: right;
}
.setup .setup-actions {
  vertical-align: middle;
}
.base-link {
  margin-left: 18px;
}
.setup .note {
  margin-top: 12px;
}
.sharing {
  margin-top: 28px;
}
.sharing h2 {
  font-size: 18px;
}
</style>
