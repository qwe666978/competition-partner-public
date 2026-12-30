<script setup lang="ts">
import { useSettingsLeave } from '../useSettingsLeave'
import { computed, reactive, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { ElButton } from 'element-plus'
import ReadState from '../../competition/moderation/ReadState.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { gamePreferenceApi as api } from './api'
import { modeLabels, validIntent, type GameItem, type GameMode } from './model'
import { useGameEditor } from './useGameEditor'
import './personal-game.css'
const intent = reactive(useGameEditor())
useSettingsLeave(
  () => intent.busy,
  () => intent.dirty,
)
const page = ref(1),
  keyword = ref(''),
  search = ref('')
const catalog = reactive(
  usePageRead(() => api.catalog(page.value, keyword.value), {
    private: true,
    key: () => `${page.value}/${keyword.value}`,
  }),
)
const known = ref<Record<string, GameItem>>({})
watch(
  () => intent.data,
  (p) => {
    if (p) known.value = { ...known.value, ...Object.fromEntries(p.games.map((s) => [s.id, s])) }
  },
)
watch(
  () => catalog.data,
  (p) => {
    if (p)
      known.value = {
        ...known.value,
        ...Object.fromEntries(p.items.map((s) => [s.id, { ...s, enabled: true }])),
      }
  },
)
watch(
  [() => intent.session.user?.id, () => intent.session.authGeneration],
  () => {
    known.value = {}
    page.value = 1
    keyword.value = search.value = ''
  },
  { flush: 'sync' },
)
const selected = computed(
  () =>
    intent.choice?.gameIds.map(
      (id) => known.value[id] ?? { id, name: '游戏状态待核对', code: '', enabled: false },
    ) ?? [],
)
const inactive = computed(() => selected.value.some((s) => !s.enabled))
function mode(event: Event) {
  const target = event.target
  if (
    !target ||
    !('value' in target) ||
    typeof target.value !== 'string' ||
    !Object.hasOwn(modeLabels, target.value)
  )
    return
  const m = target.value as GameMode
  intent.choice = {
    mode: m,
    gameIds: m === 'SELECTED' ? [...(intent.choice?.gameIds ?? [])] : [],
  }
}
function toggle(id: string) {
  if (!intent.choice) return
  const ids = intent.choice.gameIds
  intent.choice = {
    ...intent.choice,
    gameIds: ids.includes(id) ? ids.filter((x) => x !== id) : [...ids, id],
  }
}
function find() {
  if (page.value === 1 && keyword.value === search.value.trim()) void catalog.reload()
  else {
    page.value = 1
    keyword.value = search.value.trim()
  }
}
</script>
<template>
  <div class="page-container account-page game-settings-page">
    <div class="page-title-row">
      <div>
        <h1>私人电竞游戏意愿</h1>
        <p>记录你愿意参与的游戏，仅本人可见。</p>
      </div>
    </div>
    <section class="form-card game-settings-section" aria-labelledby="game-intent-title">
      <div class="game-section-heading">
        <h2 id="game-intent-title">私人游戏意愿</h2>
        <ElButton :disabled="intent.busy || intent.loading" @click="intent.requestRead"
          >读取游戏意愿</ElButton
        >
      </div>
      <p>未填写不等于不愿参加。本页只保存私人选择，不会开启匹配或公开。</p>
      <FeedbackAlert :message="intent.feedback" :type="intent.saved ? 'success' : 'error'" />
      <div v-if="intent.discard" role="alert">
        <p>重新读取会放弃本项未保存的选择，是否继续？</p>
        <ElButton @click="intent.reload">确认重读游戏意愿</ElButton
        ><ElButton @click="intent.discard = false">保留本项选择</ElButton>
      </div>
      <ReadState
        :loading="intent.loading || intent.session.loading"
        :error="intent.error || intent.session.error"
        :status="intent.status"
        :login="!intent.session.user && !intent.session.error"
        @retry="intent.session.user ? intent.requestRead() : intent.retry()"
      >
        <form
          v-if="intent.data && intent.choice"
          data-testid="game-intent-form"
          @submit.prevent="!inactive && intent.save()"
        >
          <p>已保存：{{ modeLabels[intent.data.mode] }}</p>
          <ul v-if="intent.data.games.length" class="game-saved-list">
            <li v-for="s in intent.data.games" :key="s.id">
              {{ s.name }}<span v-if="!s.enabled">（已停用）</span>
            </li>
          </ul>
          <fieldset :disabled="intent.disabled">
            <legend>本次私人选择</legend>
            <label for="game-mode">游戏意愿</label
            ><select id="game-mode" :value="intent.choice.mode" @change="mode">
              <option v-for="(label, key) in modeLabels" :key="key" :value="key">
                {{ label }}
              </option>
            </select>
            <div v-if="intent.choice.mode === 'SELECTED'" class="game-catalog">
              <p id="game-selection-help">
                选择1～5个启用游戏，可跨页选择。已选 {{ selected.length }} / 5。
              </p>
              <ul aria-label="本次已选游戏">
                <li v-for="s in selected" :key="s.id">
                  {{ s.name }}{{ s.enabled ? '' : '（已停用或待核对）' }}
                  <button type="button" :aria-label="`移除${s.name}`" @click="toggle(s.id)">
                    移除
                  </button>
                </li>
              </ul>
              <p v-if="inactive" role="alert">
                已选游戏含停用或未知项，请移除或改为未填写／暂无意愿后保存。
              </p>
              <div class="game-search">
                <label for="game-search">查找启用游戏</label
                ><input
                  id="game-search"
                  v-model="search"
                  maxlength="60"
                  @keydown.enter.prevent="find"
                /><ElButton :disabled="catalog.loading" @click="find">查找游戏</ElButton>
              </div>
              <ReadState
                :loading="catalog.loading"
                :error="catalog.error"
                :status="catalog.status"
                @retry="catalog.reload"
              >
                <div v-if="catalog.data">
                  <p v-if="!catalog.data.items.length" role="status">
                    <template v-if="keyword"
                      >没有匹配“{{ keyword }}”的启用游戏。请更换关键词或清空后重新查找。</template
                    >
                    <template v-else-if="page === 1"
                      >没有可选择的启用游戏。
                      <RouterLink
                        v-if="intent.session.user?.roles.includes('ADMIN')"
                        to="/admin/matching-games"
                        >维护游戏、平台和区服</RouterLink
                      >
                      <span v-else>请联系本机管理员核对并启用游戏。</span>可以先保留未填写。
                    </template>
                    <template v-else>这一页已没有选项，请返回上一页。</template>
                  </p>
                  <div v-else class="game-options">
                    <label v-for="s in catalog.data.items" :key="s.id"
                      ><input
                        type="checkbox"
                        :value="s.id"
                        :checked="intent.choice.gameIds.includes(s.id)"
                        :disabled="selected.length >= 5 && !intent.choice.gameIds.includes(s.id)"
                        aria-describedby="game-selection-help"
                        @change="toggle(s.id)"
                      />{{ s.name }}</label
                    >
                  </div>
                  <div class="game-pagination">
                    <ElButton :disabled="page <= 1 || catalog.loading" @click="page--"
                      >上一页游戏</ElButton
                    ><span>第 {{ page }} 页</span
                    ><ElButton
                      :disabled="page * 20 >= catalog.data.total || catalog.loading"
                      @click="page++"
                      >下一页游戏</ElButton
                    >
                  </div>
                </div>
              </ReadState>
            </div>
            <p v-if="intent.dirty" role="status">游戏意愿有未保存的选择。</p>
            <label class="game-check"
              ><input
                id="game-intent-confirm"
                v-model="intent.confirmed"
                type="checkbox"
                :disabled="!intent.dirty || !validIntent(intent.choice) || inactive"
              />确认保存本次私人游戏意愿</label
            >
          </fieldset>
          <ElButton
            type="primary"
            native-type="submit"
            :disabled="!intent.canSave || inactive"
            :loading="intent.busy"
            >保存游戏意愿</ElButton
          >
        </form>
      </ReadState>
      <p class="game-limit-note">
        填写不代表游戏水平、官方参赛资格或平台、区服兼容；不会自动申请或入队。
      </p>
    </section>
  </div>
</template>
