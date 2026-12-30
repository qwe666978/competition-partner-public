<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute, onBeforeRouteLeave, onBeforeRouteUpdate } from 'vue-router'
import { http } from '../../../api/http'
import { useWorkspaceAction } from '../../../components/useWorkspaceAction'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { actionKeys } from '../../competition/moderation/actionKeys'
import { catalogPath, describe, getData, type Draft, type Catalog, type Mode } from './api'
import '../../../styles/workspace.css'
const route = useRoute()
const team = computed(() => String(route.params.id))
const base = computed(() => '/account/teams/' + team.value)
const endpoint = computed(() => '/me/teams/' + team.value + '/game-jobs')
const page = usePageRead(
  async () => {
    if (!/^[1-9][0-9]{0,18}$/.test(team.value)) throw new Error('团队编号无效')
    const draft = await getData<Draft>(endpoint.value)
    const catalog =
      draft.available && draft.gameId ? await getData<Catalog>(catalogPath(draft.gameId)) : null
    return { draft, catalog }
  },
  { private: true, key: () => team.value },
)
const { session, data, loading, error, status, retry } = page
const { busy, feedback, failed, perform } = useWorkspaceAction(page)
const operation = actionKeys()
const code = ref(''),
  roleMode = ref<Mode>('UNKNOWN'),
  roleId = ref<string | null>(null),
  hard = ref(false),
  useTier = ref(false)
const low = ref(1),
  high = ref(1),
  target = ref<number | null>(null)
const job = computed(() => data.value?.draft.jobs.find((j) => j.code === code.value))
const season = computed(() => data.value?.catalog?.seasons[0])
watch(data, (v) => {
  if (!v?.draft.jobs.some((j) => j.code === code.value)) code.value = v?.draft.jobs[0]?.code ?? ''
  operation.clear()
})
const editable = computed(
  () => data.value?.draft.reviewStatus === 'DRAFT' && data.value.draft.lifecycle === 'ACTIVE',
)
const confirmed = ref(false),
  initial = ref('')
const form = computed(() =>
  JSON.stringify([
    roleMode.value,
    roleId.value,
    hard.value,
    useTier.value,
    low.value,
    high.value,
    target.value,
  ]),
)
const dirty = computed(() => !!job.value && form.value !== initial.value)
const leave = () =>
  !busy.value && (!dirty.value || globalThis.confirm('要放弃这份未保存的岗位要求吗？'))
onBeforeRouteLeave(leave)
onBeforeRouteUpdate(leave)
function change(event: Event) {
  const element = event.target as globalThis.HTMLSelectElement
  if (!leave()) {
    element.value = code.value
    return
  }
  code.value = element.value
  feedback.value = ''
}
watch(job, (j) => {
  const current = j?.requirement
  roleMode.value = current?.roleMode ?? 'UNKNOWN'
  roleId.value = data.value?.catalog?.roles.find((r) => r.id === current?.roleId)?.id ?? null
  hard.value = !!current?.requiredRole
  useTier.value = !!season.value && season.value.id === current?.seasonId
  low.value = useTier.value ? (current?.minTier ?? 1) : 1
  high.value = useTier.value ? (current?.maxTier ?? 1) : (season.value?.tiers.length ?? 1)
  target.value = useTier.value ? (current?.targetTier ?? null) : null
  initial.value = form.value
  confirmed.value = false
})
watch(form, () => (confirmed.value = false))
const invalid = computed(
  () =>
    (roleMode.value === 'SELECTED' && !roleId.value) ||
    (useTier.value &&
      (!season.value ||
        low.value > high.value ||
        (target.value != null && (target.value < low.value || target.value > high.value)))),
)
async function save(clear = false) {
  if (!data.value || !editable.value || !job.value || busy.value) return
  if (
    clear
      ? !globalThis.confirm('清空这一岗位的电竞位置和段位要求？已审记录不会改变。')
      : !confirmed.value || invalid.value
  )
    return
  const active = !clear && useTier.value
  const role = !clear && roleMode.value === 'SELECTED'
  const body = {
    expectedVersion: data.value.draft.teamVersion,
    roleMode: clear ? 'UNKNOWN' : roleMode.value,
    roleId: role ? roleId.value : null,
    requiredRole: role && hard.value,
    seasonId: active ? season.value?.id : null,
    minTier: active ? low.value : null,
    maxTier: active ? high.value : null,
    targetTier: active ? target.value : null,
  }
  const path = endpoint.value + '/' + code.value
  const headers = { 'Idempotency-Key': operation.forRequest('gameJob', path, body) }
  await perform(
    () => http.put(path, body, { headers }),
    clear ? '已清空本岗位的要求。' : '已保存草稿。提交并通过审核后，才会用于推荐。',
  )
}
</script>
<template>
  <main class="page-container workspace">
    <RouterLink :to="base">返回团队</RouterLink>
    <h1>电竞岗位要求</h1>
    <p>先核对团队游戏、平台和区服，再分别填写岗位。训练时间取自团队时段和岗位时间要求。</p>
    <nav class="toolbar">
      <RouterLink
        v-for="(label, path) in {
          game: '游戏',
          'game-platform': '平台',
          'game-region': '区服',
          schedule: '训练时段',
          'position-time': '岗位时间',
          matching: '目标与偏好',
        }"
        :key="path"
        :to="base + '/' + path"
        >{{ label }}</RouterLink
      >
    </nav>
    <ReadState
      :login="!session.user"
      :loading="loading"
      :error="error"
      :status="status"
      @retry="retry"
    />
    <section v-if="data && !loading && !error" class="sheet">
      <h2>
        {{ data.catalog?.gameName ?? '待选择游戏' }} · {{ data.draft.regionName ?? '待选择区服' }}
      </h2>
      <p v-if="!data.draft.available" class="problem">
        请先选择已启用的游戏、平台和区服。若要更换原区服，请先清空各岗位的要求。
      </p>
      <p v-if="!editable">当前招募不可编辑。请在可编辑的草稿中操作。</p>
      <RouterLink v-if="!job" :to="base + '/recruitment'">先创建招募岗位</RouterLink>
      <form v-else @submit.prevent="save()">
        <label class="field"
          >当前岗位<select :value="code" :disabled="busy" @change="change">
            <option v-for="j in data.draft.jobs" :value="j.code" :key="j.code">
              {{ j.title }} · {{ j.code }}
            </option>
          </select></label
        >
        <p v-if="job.requirement" class="callout">原草稿 · {{ describe(job.requirement) }}</p>
        <fieldset v-if="data.catalog" :disabled="busy || !editable">
          <div class="fields">
            <label class="field"
              >位置要求<select v-model="roleMode">
                <option value="UNKNOWN">未填写</option>
                <option value="ANY">位置不限</option>
                <option value="SELECTED">指定位置</option>
              </select></label
            >
            <label class="field" v-if="roleMode === 'SELECTED'"
              >选择位置<select v-model="roleId">
                <option :value="null">请选择</option>
                <option v-for="r in data.catalog.roles" :value="r.id" :key="r.id">
                  {{ r.name }}
                </option>
              </select></label
            >
            <label v-if="roleMode === 'SELECTED'" class="choice"
              ><input v-model="hard" type="checkbox" />匹配必需</label
            >
          </div>
          <template v-if="season">
            <label class="choice"
              ><input v-model="useTier" type="checkbox" />按 {{ season.name }} 核对段位</label
            >
            <div class="fields" v-if="useTier">
              <label class="field"
                >最低段位<select v-model="low">
                  <option v-for="(v, i) in season.tiers" :value="i + 1" :key="i">{{ v }}</option>
                </select></label
              >
              <label class="field"
                >最高段位<select v-model="high">
                  <option v-for="(v, i) in season.tiers" :value="i + 1" :key="i">{{ v }}</option>
                </select></label
              >
              <label class="field"
                >目标段位<select v-model="target">
                  <option :value="null">未填写</option>
                  <option v-for="(v, i) in season.tiers" :value="i + 1" :key="i">{{ v }}</option>
                </select></label
              >
            </div>
            <p>
              最低和最高段位均可参加匹配。目标只影响适配分。未声明赛季或位置时，岗位进入待确认区。
            </p>
          </template>
          <p v-else>暂无启用赛季，请联系本机管理员。</p>
          <p v-if="invalid" class="problem">请核对指定位置、段位上下限和目标段位。</p>
          <label class="choice"
            ><input
              v-model="confirmed"
              type="checkbox"
            />我已核对当前岗位和赛季，按本次选择更新草稿</label
          >
        </fieldset>
        <div class="toolbar">
          <button
            v-if="data.catalog"
            class="primary"
            :disabled="!editable || !confirmed || invalid || busy"
          >
            保存岗位要求
          </button>
          <button
            type="button"
            v-if="job.requirement"
            :disabled="!editable || busy"
            @click="save(true)"
          >
            清空本岗位要求
          </button>
          <button type="button" :disabled="busy" @click="retry">重新读取</button>
        </div>
      </form>
    </section>
    <p role="status" :class="failed ? 'problem' : 'success'">{{ feedback }}</p>
  </main>
</template>
