<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElButton } from 'element-plus'
import ReadState from '../../competition/moderation/ReadState.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { useSportEditor } from '../personal-sport/useSportEditor'
import {
  venueSettingsApi as api,
  modes,
  toChoice,
  sameChoice,
  validChoice,
  type Choice,
  type Preference,
} from './api'
import type { SportItem } from '../personal-sport/model'
const props = defineProps<{ cityId: string }>()
const emit = defineEmits<{ state: [dirty: boolean, busy: boolean]; saved: [value: Preference] }>()
const editor = reactive(
  useSportEditor(
    () => api.read(props.cityId),
    toChoice,
    (v, c) => api.save(props.cityId, v, c),
    sameChoice,
    validChoice,
  ),
)
const n = ref(1),
  keyword = ref(''),
  search = ref('')
const catalog = reactive(
  usePageRead(() => api.catalog(props.cityId, n.value, keyword.value), {
    private: true,
    key: () => `${props.cityId}/${n.value}/${keyword.value}`,
  }),
)
const known = ref<Record<string, SportItem>>({})
watch(
  () => editor.data,
  (p) => {
    if (p) known.value = { ...known.value, ...Object.fromEntries(p.venues.map((s) => [s.id, s])) }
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
  [() => editor.session.user?.id, () => editor.session.authGeneration],
  () => {
    known.value = {}
    n.value = 1
    search.value = keyword.value = ''
  },
  { flush: 'sync' },
)
watch(
  [() => editor.dirty || editor.blocked, () => editor.busy],
  ([dirty, busy]) => emit('state', dirty, busy),
  { immediate: true, flush: 'sync' },
)
watch(
  () => editor.saved,
  (saved) => {
    if (saved && editor.data) emit('saved', editor.data)
  },
)
const selected = computed(
  () =>
    editor.choice?.venueIds.map(
      (id) => known.value[id] ?? { id, code: '', name: '场地状态待核对', enabled: false },
    ) ?? [],
)
const unavailable = computed(
  () =>
    editor.choice?.mode !== 'UNKNOWN' &&
    (!editor.data?.city.enabled ||
      (editor.choice?.mode === 'SELECTED' &&
        (selected.value.some((s) => !s.enabled) || !!catalog.error || catalog.loading))),
)
function mode(e: Event) {
  const m = (e.target as globalThis.HTMLSelectElement).value as Choice['mode']
  if (Object.hasOwn(modes, m))
    editor.choice = {
      mode: m,
      venueIds: m === 'SELECTED' ? [...(editor.choice?.venueIds ?? [])] : [],
    }
}
function toggle(id: string) {
  if (!editor.choice) return
  const ids = editor.choice.venueIds
  editor.choice = {
    ...editor.choice,
    venueIds: ids.includes(id) ? ids.filter((s) => s !== id) : [...ids, id],
  }
}
function find() {
  if (n.value === 1 && keyword.value === search.value.trim()) void catalog.reload()
  else {
    n.value = 1
    keyword.value = search.value.trim()
  }
}
</script>
<template>
  <section class="form-card sport-settings-section" aria-labelledby="venue-editor-title">
    <div class="sport-section-heading">
      <h2 id="venue-editor-title">编辑私人场地意愿</h2>
      <ElButton :disabled="editor.busy || editor.loading" @click="editor.requestRead"
        >重新读取场地意愿</ElButton
      >
    </div>
    <FeedbackAlert :message="editor.feedback" :type="editor.saved ? 'success' : 'error'" />
    <div v-if="editor.discard" role="alert">
      <p>重读将放弃未保存选择，并核对保存结果。</p>
      <ElButton @click="editor.reload">确认重读场地意愿</ElButton
      ><ElButton @click="editor.discard = false">保留场地选择</ElButton>
    </div>
    <ReadState
      :loading="editor.loading || editor.session.loading"
      :error="editor.error || editor.session.error"
      :status="editor.status"
      :login="!editor.session.user && !editor.session.error"
      @retry="editor.requestRead"
    >
      <form
        v-if="editor.data && editor.choice"
        data-testid="venue-form"
        @submit.prevent="!unavailable && editor.save()"
      >
        <p>
          <strong>所属城市：{{ editor.data.city.cityName }}</strong
          ><span v-if="!editor.data.city.enabled">（已停用）</span>
        </p>
        <p>已保存：{{ modes[editor.data.mode] }}</p>
        <ul class="sport-saved-list" aria-label="已保存场地">
          <li v-for="p in editor.data.venues" :key="p.id">
            {{ p.name }}<span v-if="!p.enabled">（已停用）</span>
          </li>
        </ul>
        <p v-if="!editor.data.city.enabled" role="status">
          保留的私人填写仍可查看。当前仅可清空为“未填写”；改选前请先核对城市启用状态。
        </p>
        <fieldset :disabled="editor.disabled">
          <legend>本次私人选择</legend>
          <label for="venue-mode">场地意愿</label
          ><select id="venue-mode" :value="editor.choice.mode" @change="mode">
            <option v-for="(label, value) in modes" :key="value" :value="value">{{ label }}</option>
          </select>
          <template v-if="editor.choice.mode === 'SELECTED'">
            <p>
              选择1～5个同城场地。这是本人自述的合作意愿与可达判断，不代表住址、距离或实际交通保证。
            </p>
            <ul aria-label="本次已选场地" class="sport-saved-list">
              <li v-for="p in selected" :key="p.id">
                {{ p.name }}<span v-if="!p.enabled">（已停用或待核对）</span>
                <button
                  type="button"
                  class="venue-remove"
                  :aria-label="'移除场地 ' + p.name"
                  @click="toggle(p.id)"
                >
                  移除
                </button>
              </li>
            </ul>
            <div class="sport-search">
              <label for="venue-search">查找启用场地</label
              ><input
                id="venue-search"
                v-model="search"
                maxlength="60"
                @keydown.enter.prevent="find"
              /><ElButton :disabled="catalog.loading" @click="find">查找场地</ElButton>
            </div>
            <ReadState
              :loading="catalog.loading"
              :error="catalog.error"
              :status="catalog.status"
              @retry="catalog.reload"
            >
              <template v-if="catalog.data"
                ><p v-if="!catalog.data.items.length">
                  没有可选场地；可调整搜索或联系管理员核对词典。
                </p>
                <div class="sport-options">
                  <label v-for="p in catalog.data.items" :key="p.id"
                    ><input
                      type="checkbox"
                      :value="p.id"
                      :checked="editor.choice.venueIds.includes(p.id)"
                      :disabled="
                        !editor.data.city.enabled ||
                        (!editor.choice.venueIds.includes(p.id) && selected.length >= 5)
                      "
                      @change="toggle(p.id)"
                    />{{ p.name }}</label
                  >
                </div>
                <div class="sport-pagination">
                  <ElButton :disabled="n <= 1" @click="n--">上一页场地</ElButton
                  ><span>场地第 {{ n }} 页 · 共 {{ catalog.data.total }} 项</span
                  ><ElButton :disabled="n * 20 >= catalog.data.total" @click="n++"
                    >下一页场地</ElButton
                  >
                </div>
              </template>
            </ReadState>
          </template>
          <p v-if="unavailable" role="status">
            当前城市或场地状态不支持保存此选择；请改选有效项或清空为“未填写”。服务器保存时会再次核对。
          </p>
          <p v-if="editor.dirty" role="status">有未保存的场地选择。</p>
          <label class="sport-check"
            ><input
              id="venue-confirm"
              v-model="editor.confirmed"
              type="checkbox"
            />确认仅保存本城市的私人场地意愿</label
          >
          <ElButton
            type="primary"
            native-type="submit"
            :loading="editor.busy"
            :disabled="!editor.canSave || unavailable"
            >保存场地意愿</ElButton
          >
        </fieldset>
      </form>
    </ReadState>
  </section>
</template>
