<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, RouterLink, onBeforeRouteLeave, onBeforeRouteUpdate } from 'vue-router'
import { http } from '../../../api/http'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { useWorkspaceAction } from '../../../components/useWorkspaceAction'
import ReadState from '../../competition/moderation/ReadState.vue'
import { catalogPath, getData, type Catalog, type Option } from './api'
import '../../../styles/workspace.css'
const route = useRoute()
const game = computed(() => String(route.params.game))
const page = usePageRead(() => getData<Catalog>(catalogPath(game.value, true)), {
  private: true,
  key: () => game.value,
})
const { session, data, loading, error, status, retry } = page
const { busy, feedback, failed, perform } = useWorkspaceAction(page)
const kind = ref<'ROLE' | 'SEASON'>('SEASON')
const code = ref(''),
  name = ref(''),
  tiers = ref(''),
  reason = ref('')
const selected = ref<Option>()
const rows = computed(() => (kind.value === 'ROLE' ? data.value?.roles : data.value?.seasons))
const levels = computed(() =>
  kind.value === 'ROLE'
    ? []
    : tiers.value
        .split(/\r?\n/)
        .map((t) => t.trim())
        .filter(Boolean),
)
const valid = computed(
  () =>
    !!reason.value.trim() &&
    (!!selected.value ||
      (/^[A-Z][A-Z0-9_]{1,39}$/.test(code.value) &&
        name.value.trim() &&
        (kind.value === 'ROLE' ||
          (levels.value.length >= 2 &&
            levels.value.length <= 50 &&
            new Set(levels.value).size === levels.value.length)))),
)
function reset() {
  code.value = ''
  name.value = ''
  tiers.value = ''
  reason.value = ''
  selected.value = undefined
}
watch([data, kind], reset)
const leave = () =>
  !(code.value || name.value || tiers.value || reason.value) ||
  globalThis.confirm('放弃未提交的编辑吗？')
onBeforeRouteLeave(leave)
onBeforeRouteUpdate(leave)
function choose(value: Option) {
  if (leave()) {
    reset()
    selected.value = value
    feedback.value = ''
  }
}
async function save() {
  if (!valid.value) return
  const target = selected.value,
    path = catalogPath(game.value, true)
  if (target) {
    await perform(
      () =>
        http.put(path + '/' + kind.value + '/' + target.id, {
          expectedVersion: target.version,
          enabled: !target.enabled,
          reason: reason.value,
        }),
      target.enabled ? '已停用，保留已有记录。' : '已启用。',
    )
  } else {
    await perform(
      () =>
        http.post(path, {
          kind: kind.value,
          code: code.value,
          name: name.value,
          tiers: levels.value,
          reason: reason.value,
        }),
      '已新增。核对内容后请单独启用。',
    )
  }
}
</script>
<template>
  <main class="page-container workspace">
    <RouterLink to="/admin/matching-games">返回电竞游戏词典</RouterLink>
    <h1>{{ data?.gameName }} · 位置与赛季</h1>
    <p>
      段位请按从低到高的顺序录入。每个游戏同时只能启用一个赛季。名称和等级顺序保存后固定，需要调整时新建一项。
    </p>
    <ReadState
      :login="!session.user"
      :loading="loading"
      :error="error"
      :status="status"
      @retry="retry"
    />
    <section v-if="data && !loading && !error" class="sheet">
      <div class="toolbar">
        <label class="field"
          >管理内容<select
            v-model="kind"
            :disabled="busy || !!selected || !!code || !!name || !!tiers || !!reason"
          >
            <option value="SEASON">赛季段位</option>
            <option value="ROLE">游戏位置</option>
          </select></label
        >
        <span v-if="!data.enabled" class="problem">父游戏已停用，玩家暂时不能选择。</span>
      </div>
      <div class="split">
        <form @submit.prevent="save">
          <fieldset :disabled="busy">
            <h2>
              {{
                selected
                  ? (selected.enabled ? '停用' : '启用') + selected.name
                  : kind === 'ROLE'
                    ? '新增位置'
                    : '新增赛季'
              }}
            </h2>
            <template v-if="!selected">
              <label class="field"
                >永久编码<input
                  v-model.trim="code"
                  required
                  maxlength="40"
                  placeholder="大写字母开头，2 至 40 个字符"
              /></label>
              <label class="field"
                >显示名称<input v-model.trim="name" required maxlength="60"
              /></label>
              <label v-if="kind === 'SEASON'" class="field"
                >段位名称 · 一行一个<textarea
                  v-model="tiers"
                  rows="6"
                  required
                  maxlength="3050"
                  placeholder="从最低段位开始，共 2 至 50 级"
                ></textarea>
              </label>
            </template>
            <p v-else>这项操作会影响可选项和匹配核对。历史资料与已有招募仍保留。</p>
            <label class="field"
              >操作原因<input v-model.trim="reason" required maxlength="400"
            /></label>
            <div class="toolbar">
              <button class="primary" :disabled="!valid">
                {{ selected ? (selected.enabled ? '确认停用' : '确认启用') : '保存为停用项' }}
              </button>
              <button type="button" @click="reset">取消编辑</button>
            </div>
          </fieldset>
          <p role="status" :class="failed ? 'problem' : 'success'">{{ feedback }}</p>
        </form>
        <div>
          <h2>{{ kind === 'ROLE' ? '位置列表' : '赛季列表' }}</h2>
          <p v-if="!rows?.length">还没有记录，请先在左侧新增。</p>
          <div class="row" v-for="item in rows" :key="item.id">
            <div>
              <strong>{{ item.name }}</strong> · {{ item.enabled ? '已启用' : '已停用' }}
              <div class="muted">{{ item.code }}</div>
              <small v-if="item.tiers.length">{{ item.tiers.join('、') }}</small>
            </div>
            <button :disabled="busy" @click="choose(item)">
              {{ item.enabled ? '停用' : '启用' }}
            </button>
          </div>
        </div>
      </div>
    </section>
  </main>
</template>
<style scoped>
.field {
  margin-bottom: 12px;
}
</style>
