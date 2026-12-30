<script setup lang="ts">
import { useSettingsLeave } from '../useSettingsLeave'
import { computed, reactive, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { ElButton } from 'element-plus'
import ReadState from '../../competition/moderation/ReadState.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { sportSettingsApi as api } from './api'
import {
  modeLabels,
  toIntent,
  sameIntent,
  validIntent,
  type SportItem,
  type SportMode,
} from './model'
import { useSportEditor } from './useSportEditor'
import './personal-sport.css'
const intent = reactive(
  useSportEditor(api.readIntent, toIntent, api.saveIntent, sameIntent, validIntent),
)
const consent = reactive(
  useSportEditor(
    api.readConsent,
    (p) => p.useForMatching,
    api.saveConsent,
    (a, b) => a === b,
    (c) => typeof c === 'boolean',
  ),
)
useSettingsLeave(
  () => intent.busy || consent.busy,
  () => intent.dirty || consent.dirty,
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
const known = ref<Record<string, SportItem>>({})
watch(
  () => intent.data,
  (p) => {
    if (p) known.value = { ...known.value, ...Object.fromEntries(p.sports.map((s) => [s.id, s])) }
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
    intent.choice?.sportIds.map(
      (id) => known.value[id] ?? { id, name: '项目状态待核对', code: '', enabled: false },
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
  const m = target.value as SportMode
  intent.choice = {
    mode: m,
    sportIds: m === 'SELECTED' ? [...(intent.choice?.sportIds ?? [])] : [],
  }
}
function toggle(id: string) {
  if (!intent.choice) return
  const ids = intent.choice.sportIds
  intent.choice = {
    ...intent.choice,
    sportIds: ids.includes(id) ? ids.filter((x) => x !== id) : [...ids, id],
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
  <div class="page-container account-page sport-settings-page">
    <div class="page-title-row">
      <div>
        <h1>运动意愿与授权</h1>
        <p>私人填写和匹配使用分别保存，由你独立决定。</p>
      </div>
    </div>
    <section class="form-card sport-settings-section" aria-labelledby="sport-intent-title">
      <div class="sport-section-heading">
        <h2 id="sport-intent-title">私人运动意愿</h2>
        <ElButton :disabled="intent.busy || intent.loading" @click="intent.requestRead"
          >读取运动意愿</ElButton
        >
      </div>
      <p>未填写不等于不愿参加。选择不会公开，也不会自动允许匹配使用。</p>
      <FeedbackAlert :message="intent.feedback" :type="intent.saved ? 'success' : 'error'" />
      <div v-if="intent.discard" role="alert">
        <p>重新读取会放弃本项未保存的选择，是否继续？</p>
        <ElButton @click="intent.reload">确认重读运动意愿</ElButton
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
          data-testid="sport-intent-form"
          @submit.prevent="!inactive && intent.save()"
        >
          <p>已保存：{{ modeLabels[intent.data.mode] }}</p>
          <ul v-if="intent.data.sports.length" class="sport-saved-list">
            <li v-for="s in intent.data.sports" :key="s.id">
              {{ s.name }}<span v-if="!s.enabled">（已停用）</span>
            </li>
          </ul>
          <fieldset :disabled="intent.disabled">
            <legend>本次私人选择</legend>
            <label for="sport-mode">运动意愿</label
            ><select id="sport-mode" :value="intent.choice.mode" @change="mode">
              <option v-for="(label, key) in modeLabels" :key="key" :value="key">
                {{ label }}
              </option>
            </select>
            <div v-if="intent.choice.mode === 'SELECTED'" class="sport-catalog">
              <p id="sport-selection-help">
                选择1～5个启用项目，可跨页选择。已选 {{ selected.length }} / 5。
              </p>
              <ul aria-label="本次已选项目">
                <li v-for="s in selected" :key="s.id">
                  {{ s.name }}{{ s.enabled ? '' : '（已停用或待核对）' }}
                  <button type="button" :aria-label="`移除${s.name}`" @click="toggle(s.id)">
                    移除
                  </button>
                </li>
              </ul>
              <p v-if="inactive" role="alert">
                已选项目含停用或未知项，请移除或改为未填写／暂无意愿后保存。
              </p>
              <div class="sport-search">
                <label for="sport-search">查找启用项目</label
                ><input
                  id="sport-search"
                  v-model="search"
                  maxlength="80"
                  @keydown.enter.prevent="find"
                /><ElButton :disabled="catalog.loading" @click="find">查找项目</ElButton>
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
                      >没有匹配“{{ keyword }}”的启用项目。请更换关键词或清空后重新查找。</template
                    >
                    <template v-else-if="page === 1"
                      >没有可选择的启用项目。
                      <RouterLink
                        v-if="intent.session.user?.roles.includes('ADMIN')"
                        to="/admin/matching-sports"
                        >维护运动项目、位置和水平量表</RouterLink
                      >
                      <span v-else>请联系本机管理员核对并启用项目。</span>可以先保留未填写。
                    </template>
                    <template v-else>这一页已没有选项，请返回上一页。</template>
                  </p>
                  <div v-else class="sport-options">
                    <label v-for="s in catalog.data.items" :key="s.id"
                      ><input
                        type="checkbox"
                        :value="s.id"
                        :checked="intent.choice.sportIds.includes(s.id)"
                        :disabled="selected.length >= 5 && !intent.choice.sportIds.includes(s.id)"
                        aria-describedby="sport-selection-help"
                        @change="toggle(s.id)"
                      />{{ s.name }}</label
                    >
                  </div>
                  <div class="sport-pagination">
                    <ElButton :disabled="page <= 1 || catalog.loading" @click="page--"
                      >上一页项目</ElButton
                    ><span>第 {{ page }} 页</span
                    ><ElButton
                      :disabled="page * 20 >= catalog.data.total || catalog.loading"
                      @click="page++"
                      >下一页项目</ElButton
                    >
                  </div>
                </div>
              </ReadState>
            </div>
            <p v-if="intent.dirty" role="status">运动意愿有未保存的选择。</p>
            <label class="sport-check"
              ><input
                id="sport-intent-confirm"
                v-model="intent.confirmed"
                type="checkbox"
                :disabled="!intent.dirty || !validIntent(intent.choice) || inactive"
              />确认保存本次私人运动意愿</label
            >
          </fieldset>
          <ElButton
            type="primary"
            native-type="submit"
            :disabled="!intent.canSave || inactive"
            :loading="intent.busy"
            >保存运动意愿</ElButton
          >
        </form>
      </ReadState>
    </section>
    <section class="form-card sport-settings-section" aria-labelledby="sport-consent-title">
      <div class="sport-section-heading">
        <h2 id="sport-consent-title">匹配使用授权</h2>
        <ElButton :disabled="consent.busy || consent.loading" @click="consent.requestRead"
          >读取使用授权</ElButton
        >
      </div>
      <p>默认关闭。仅有效成年账号可开启；关闭后保留私人填写，不改变发现、邀请、履历或其他授权。</p>
      <FeedbackAlert :message="consent.feedback" :type="consent.saved ? 'success' : 'error'" />
      <div v-if="consent.discard" role="alert">
        <p>重新读取会放弃本项未保存的选择，是否继续？</p>
        <ElButton @click="consent.reload">确认重读使用授权</ElButton
        ><ElButton @click="consent.discard = false">保留本项选择</ElButton>
      </div>
      <ReadState
        :loading="consent.loading || consent.session.loading"
        :error="consent.error || consent.session.error"
        :status="consent.status"
        :login="!consent.session.user && !consent.session.error"
        @retry="consent.session.user ? consent.requestRead() : consent.retry()"
      >
        <form
          v-if="consent.data && consent.choice !== null"
          data-testid="sport-consent-form"
          @submit.prevent="consent.save"
        >
          <p>已保存授权：{{ consent.data.useForMatching ? '允许使用' : '不允许使用' }}</p>
          <fieldset :disabled="consent.disabled">
            <legend>本次使用授权</legend>
            <label class="sport-check"
              ><input
                id="sport-use"
                :checked="consent.choice"
                type="checkbox"
                @change="consent.choice = ($event.target as HTMLInputElement).checked"
              />允许将运动意愿用于本人匹配核对</label
            ><label class="sport-check"
              ><input
                id="sport-consent-confirm"
                v-model="consent.confirmed"
                type="checkbox"
                :disabled="!consent.dirty"
              />确认保存本次独立使用授权</label
            >
          </fieldset>
          <ElButton
            type="primary"
            native-type="submit"
            :disabled="!consent.canSave"
            :loading="consent.busy"
            >保存使用授权</ElButton
          >
        </form>
      </ReadState>
      <p class="sport-limit-note">
        体育推荐按运动项目、位置、水平、场地和共同时间等条件核对。这里的使用授权不向队长公开私人填写。队长推荐还需独立摘要授权，申请和入队规则保持不变。
      </p>
    </section>
  </div>
</template>
