<script setup lang="ts">
import { esportsEnabled } from '../../release/features'
import { computed, inject, ref, watch } from 'vue'
import ProfileDiagnosis from './ProfileDiagnosis.vue'
import { areas, type Area } from '../setup/links'
import { setupLink } from '../setup/links'
import { emptyPreview, positionPreview, offerExplanation } from '../../assistant/context'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { categories, sorts, labels, readRecommendations, type Item } from './api'
import { useInvitationSelection } from '../../team/invitations/invitation-selection'
import CompetitionPicker from './CompetitionPicker.vue'
const visibleCategories = computed(() =>
  Object.fromEntries(
    Object.entries(categories).filter(([code]) => code !== 'ESPORTS' || esportsEnabled.value),
  ),
)
const selection = useInvitationSelection()
const explain = inject(offerExplanation, null)
function explainPosition(item: Item) {
  if (team.value || !session.user || item.userId !== null) return
  const preview = positionPreview(item)
  if (preview) explain?.(preview)
}
const route = useRoute(),
  router = useRouter()
const team = computed(() => (typeof route.params.id === 'string' ? route.params.id : undefined))
const code = computed(() => (typeof route.params.code === 'string' ? route.params.code : undefined))
const params = () => {
  const result: Record<string, string> = {}
  for (const [key, value] of Object.entries(route.query)) {
    if (
      ![
        'sort',
        'categoryCode',
        'scopeId',
        'candidateId',
        'expectedRecruitmentVersion',
        'cursor',
      ].includes(key) ||
      typeof value !== 'string' ||
      !value
    )
      throw new Error('筛选参数不正确')
    result[key] = value
  }
  return result
}
const { session, data, loading, error, status, reload, retry } = usePageRead(
  () => readRecommendations(team.value, code.value, params()),
  { private: true, key: () => route.fullPath },
)
const category = computed(() => String(route.query.categoryCode ?? ''))
const setup = computed(() => setupLink(category.value))
const eventList = computed(() => ({
  path: '/competitions',
  query: { entryMode: 'TEAM', teamCreatable: 'true', categoryCode: category.value || undefined },
}))
const noPublicJobs = computed(
  () => !team.value && data.value?.emptyReason === 'NO_PUBLIC_POSITIONS',
)
const diagnosis = ref<Area>()
watch(
  [
    data,
    () => route.fullPath,
    () => session.user?.id,
    () => session.authGeneration,
    esportsEnabled,
  ],
  () => {
    diagnosis.value = undefined
  },
)
const diagnostics = computed(() => {
  if (team.value || !session.user || !data.value || noPublicJobs.value) return []
  const scope = (code: string): Area =>
    code === 'SPORTS' ? 'sports' : code === 'ESPORTS' ? 'esports' : 'general'
  const possible = new Set<Area>()
  if (data.value.emptyReason === 'NO_AVAILABLE_MATCH') {
    // 不指定领域的岗位推荐只覆盖知识与创作四类。
    possible.add(scope(category.value))
  }
  for (const item of data.value.items) {
    if (item.userId === null && (item.status !== 'RANKED' || item.parts.some((p) => !p.known)))
      possible.add(scope(item.categoryCode))
  }
  return [...possible].filter((a) => a !== 'esports' || esportsEnabled.value)
})
const emptyExplanation = computed(() =>
  team.value || !session.user || data.value?.items.length
    ? null
    : emptyPreview(data.value?.emptyReason, category.value),
)
function explainEmpty() {
  if (emptyExplanation.value) explain?.(emptyExplanation.value)
}
async function invite(item: Item) {
  if (
    !session.user ||
    !item.userId ||
    item.teamId !== team.value ||
    item.positionCode !== code.value
  )
    return
  const path = '/account/teams/' + item.teamId + '/invitations/new'
  selection.choose({
    teamId: item.teamId,
    target: item.userId,
    position: item.positionCode,
    version: item.recruitmentVersion,
  })
  try {
    await router.push(path)
  } finally {
    if (router.currentRoute.value.path !== path) selection.clear()
  }
}
function chooseCompetition(id: string, category: string) {
  const query = {
    ...route.query,
    scopeId: id || undefined,
    categoryCode: id ? category : route.query.categoryCode,
    cursor: undefined,
  }
  void router.push({ path: route.path, query })
}
async function filter(key: string, event: Event) {
  const query = { ...route.query }
  delete query.cursor
  if (key === 'categoryCode') delete query.scopeId
  const value = (event.target as unknown as { value: string }).value
  if (value) query[key] = value
  else delete query[key]
  await router.push({ path: route.path, query })
}
</script>
<template>
  <main class="page-container account-page recommendation-page">
    <RouterLink v-if="team" :to="'/account/teams/' + team">返回团队详情</RouterLink>
    <h1>{{ team ? '为岗位寻找合作对象' : '我的合作岗位推荐' }}</h1>
    <p>适配度只衡量合作条件。参赛资格须向主办方确认，申请与入队时会重新核对条件。</p>
    <p v-if="team">
      仅对同时允许使用和展示摘要的字段评分。私有事实、材料和联系方式不会显示。候选编号仅供邀请时核对。
    </p>
    <nav
      class="settings-links"
      v-if="!team && session.user && (loading || !data || data.items.length || noPublicJobs)"
      aria-label="我的匹配设置"
    >
      <RouterLink :to="setup">匹配资料与授权</RouterLink>
    </nav>
    <div v-if="session.user" class="recommendation-filters" :class="{ 'captain-filters': team }">
      <CompetitionPicker
        v-if="!team"
        :selected="String(route.query.scopeId ?? '')"
        :disabled="loading"
        @choose="chooseCompetition"
      />
      <label v-else
        >合作对象编号（可选）
        <input
          aria-label="推荐合作对象编号"
          :value="route.query.candidateId ?? ''"
          inputmode="numeric"
          :disabled="loading"
          placeholder="缩小计算范围"
          @change="filter('candidateId', $event)"
        />
      </label>
      <label v-if="!team"
        >领域
        <select
          aria-label="推荐领域"
          :value="route.query.categoryCode ?? ''"
          :disabled="loading"
          @change="filter('categoryCode', $event)"
        >
          <option value="">知识与创作四类</option>
          <option v-for="(name, key) in visibleCategories" :key="key" :value="key">
            {{ name }}
          </option>
        </select></label
      >
      <label
        >排序
        <select
          aria-label="推荐排序"
          :value="route.query.sort ?? 'SCORE_DESC'"
          :disabled="loading"
          @change="filter('sort', $event)"
        >
          <option v-for="(name, key) in sorts" :key="key" :value="key">{{ name }}</option>
        </select></label
      >
      <button class="reload-recommendations" type="button" :disabled="loading" @click="reload">
        重新读取
      </button>
    </div>
    <ReadState
      :loading="loading"
      :error="error"
      :status="status"
      :login="!session.user"
      @retry="retry"
    />
    <template v-if="data && !loading && !error && session.user">
      <p v-if="!data.items.length" role="status" class="empty-recommendations">
        <template v-if="team">
          <strong>暂无可列出的合作对象</strong>
          请检查岗位空缺和招募状态。未授权被发现的成员不会列出。
        </template>
        <template v-else>
          <template v-if="noPublicJobs">
            <strong>这个范围暂时没有公开招募的岗位</strong>
            可以换个领域、放宽赛事筛选，或从团队赛详情发起招募。无需为此更改资料授权。
          </template>
          <template v-else-if="data.emptyReason === 'NO_AVAILABLE_MATCH'">
            <strong>有公开岗位，本次没有可推荐的结果</strong>
            席位、已有团队关系和合作条件都可能影响结果。可以自行查看招募，或核对匹配资料。
          </template>
          <template v-else
            ><strong>当前范围没有可列出的岗位或合作对象。</strong>请尝试其他筛选条件。</template
          >
          <span class="empty-actions">
            <RouterLink
              v-if="
                route.query.scopeId ||
                route.query.categoryCode ||
                route.query.cursor ||
                route.query.sort
              "
              to="/account/recommendations"
              >清除筛选</RouterLink
            >
            <RouterLink to="/teams">浏览公开招募</RouterLink>
            <RouterLink v-if="noPublicJobs" :to="eventList">查看团队赛事</RouterLink>
            <RouterLink v-else :to="setup">检查资料与授权</RouterLink>
            <button
              v-if="explain && emptyExplanation"
              type="button"
              class="text-link"
              @click="explainEmpty"
            >
              请助手解释空结果
            </button>
          </span>
        </template>
      </p>
      <div v-if="diagnostics.length" class="diagnostics">
        <div class="diagnosis-controls" role="group" aria-label="按领域检查我的匹配条件">
          <strong>推荐诊断</strong>
          <button
            v-for="area in diagnostics"
            :key="area"
            type="button"
            :aria-expanded="area === diagnosis"
            @click="diagnosis = area === diagnosis ? undefined : area"
          >
            {{ area === diagnosis ? '收起' : '检查' }}{{ areas[area] }}资料
          </button>
        </div>
        <ProfileDiagnosis
          v-if="diagnosis && diagnostics.includes(diagnosis)"
          :key="diagnosis"
          :area="diagnosis"
        />
      </div>
      <details class="rule-note" :open="data.items.length > 0">
        <summary>排序范围与适配度说明</summary>
        <p>{{ data.notice }}</p>
      </details>
      <article
        v-for="item in data.items"
        :key="`${item.teamId}/${item.positionCode}/${item.userId}`"
        class="recommendation-card"
      >
        <h2>
          {{ item.userId ? `合作对象 #${item.userId}` : item.teamName }} · {{ item.positionTitle }}
        </h2>
        <strong
          >{{ labels[item.status]
          }}<span v-if="item.score !== null"> · {{ item.score }} / 100</span></strong
        >
        <p>{{ item.confirmation }}</p>
        <p v-if="item.coverage !== null">可用字段覆盖度 {{ Math.round(item.coverage * 100) }}%</p>
        <ul v-if="item.reasons.length">
          <li v-for="reason in item.reasons" :key="reason">{{ reason }}</li>
        </ul>
        <p v-if="!team && !item.userId && item.status !== 'RANKED'">
          <RouterLink :to="setupLink(item.categoryCode)">核对这个领域的资料与授权</RouterLink>
        </p>
        <details v-if="item.parts.length && item.status !== 'NEEDS_CONFIRMATION'">
          <summary>规则贡献与缺失项</summary>
          <ul>
            <li v-for="part in item.parts" :key="part.feature">
              {{ labels[part.feature] ?? part.feature }}：权重
              {{ Math.round(part.weight * 100) }}%，{{ part.known ? '已知' : '资料或授权不足'
              }}<span v-if="part.contribution !== null">，贡献 {{ part.contribution }}</span>
            </li>
          </ul>
        </details>
        <p>{{ item.officialEligibility }}</p>
        <small>规则 {{ item.ruleVersion }} / {{ item.policyVersion }}</small>
        <p>
          <RouterLink :to="`/teams/${item.teamId}`">查看招募与岗位</RouterLink
          ><span v-if="explain && !team && item.userId === null">
            ·
            <button class="text-link" type="button" @click="explainPosition(item)">
              请助手解释这条推荐
            </button></span
          >
          <span v-if="item.userId">
            ·
            <button class="text-link" type="button" @click="invite(item)">填写邀请</button>
            （带入对象与岗位，确认后才发送）</span
          >
        </p>
      </article>
      <RouterLink
        v-if="data.nextCursor"
        :to="{ path: route.path, query: { ...route.query, cursor: data.nextCursor } }"
        >下一页</RouterLink
      >
      <RouterLink
        v-if="route.query.cursor"
        :to="{ path: route.path, query: { ...route.query, cursor: undefined } }"
        >从头读取</RouterLink
      >
    </template>
  </main>
</template>
<style scoped>
.recommendation-page {
  container-type: inline-size;
  max-width: 1100px;
  margin: 32px auto;
}
.diagnosis-controls {
  display: flex;
  gap: 12px;
  align-items: center;
  margin: 18px 0;
  flex-wrap: wrap;
}
.diagnosis-controls button {
  font: inherit;
  background: white;
  padding: 7px 12px;
  border-radius: 7px;
  border: 1px solid var(--line);
}
.diagnosis-controls button[aria-expanded='true'],
.diagnosis-controls button:hover {
  background: #f4f6ff;
  border-color: var(--brand);
}
.recommendation-filters {
  display: grid;
  grid-template-columns: minmax(0, 2fr) minmax(170px, 1fr) minmax(150px, 1fr) auto;
  gap: 12px 16px;
  align-items: end;
  margin: 24px 0;
}
.recommendation-filters.captain-filters {
  grid-template-columns: minmax(230px, 2fr) minmax(160px, 1fr) auto;
}
@container (max-width: 760px) {
  .recommendation-filters,
  .recommendation-filters.captain-filters {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
.recommendation-card {
  border: 1px solid #d9dfea;
  border-radius: 12px;
  padding: 24px;
  margin: 20px 0;
}
.recommendation-card h2 {
  font-size: 20px;
}
.recommendation-filters > label {
  display: grid;
  min-width: 0;
  gap: 6px;
}
.recommendation-filters > label > :is(input, select),
.recommendation-filters > .reload-recommendations {
  min-width: 0;
  font: inherit;
  color: var(--ink);
  padding: 8px 12px;
  min-height: 42px;
  border: 1px solid #c9d4e6;
  border-radius: 7px;
  background: white;
}
.recommendation-page a,
.recommendation-page button {
  color: var(--brand);
  cursor: pointer;
}
.settings-links,
.empty-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px 22px;
  margin-top: 14px;
}
.recommendation-page .empty-recommendations {
  padding: 32px;
  border-radius: 12px;
  border: 1px solid var(--line);
  color: #506481;
  background: white;
  line-height: 1.7;
  margin: 8px 0 20px;
}
.empty-recommendations strong {
  display: block;
  margin-bottom: 6px;
  color: var(--ink);
  font-size: 20px;
}
.rule-note {
  font-size: 14px;
  color: #52647f;
  line-height: 1.7;
}
.recommendation-page button.text-link {
  font: inherit;
  border: 0;
  background: none;
  padding: 0;
}
.recommendation-page p {
  margin: 9px 0;
}
.recommendation-page summary {
  cursor: pointer;
}
.recommendation-page button:disabled {
  cursor: wait;
  color: #64738a;
}
.recommendation-page a:hover,
.recommendation-page button:hover {
  text-decoration: underline;
  text-underline-offset: 4px;
}
small {
  color: #65718a;
}
</style>
