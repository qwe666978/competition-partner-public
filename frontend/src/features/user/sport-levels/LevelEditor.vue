<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElButton } from 'element-plus'
import ReadState from '../../competition/moderation/ReadState.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { useSportEditor } from '../personal-sport/useSportEditor'
import {
  levelSettingsApi as api,
  modes,
  toChoice,
  sameChoice,
  validChoice,
  type Choice,
  type Preference,
} from './api'
const props = defineProps<{ sportId: string }>()
const emit = defineEmits<{
  state: [dirty: boolean, busy: boolean]
  saved: [value: Preference]
  accessLost: [status: number]
}>()
const editor = reactive(
  useSportEditor(
    () => api.read(props.sportId),
    toChoice,
    (v, c) => api.save(props.sportId, v, c),
    sameChoice,
    validChoice,
  ),
)
const round = ref(0)
const eligible = computed(() => !!editor.data?.sportSelected && !!editor.data?.sport.enabled)
const available = reactive(
  usePageRead(() => (eligible.value ? api.available(props.sportId) : Promise.resolve(null)), {
    private: true,
    key: () => `${props.sportId}/${round.value}`,
  }),
)
watch(
  () => editor.data,
  () => {
    round.value++
    editor.confirmed = false
  },
)
watch(
  () => available.data,
  () => {
    editor.confirmed = false
  },
)
watch(
  () => available.status,
  (status) => {
    if (status === 401 || status === 403) {
      editor.status = status
      editor.error = available.error
      editor.data = null
      editor.choice = null
    }
  },
)
watch(
  () => editor.status,
  (status) => {
    if (status === 401 || status === 403) emit('accessLost', status)
  },
)
const scale = computed(() =>
  eligible.value && !available.loading && !available.error ? (available.data?.scale ?? null) : null,
)
const unavailable = computed(
  () =>
    editor.choice?.mode === 'SELECTED' &&
    (!eligible.value ||
      !scale.value ||
      editor.choice.scaleId !== scale.value.id ||
      !scale.value.levels.some((l) => l.index === editor.choice?.levelIndex)),
)
watch(
  [() => editor.dirty || editor.blocked, () => editor.busy || editor.loading || available.loading],
  ([dirty, busy]) => emit('state', dirty, busy),
  { immediate: true, flush: 'sync' },
)
watch(
  () => editor.saved,
  (saved) => {
    if (saved && editor.data) emit('saved', editor.data)
  },
)
function mode(event: Event) {
  const m = (event.target as globalThis.HTMLSelectElement).value as Choice['mode']
  if (Object.hasOwn(modes, m)) editor.choice = { mode: m, scaleId: null, levelIndex: null }
}
function selectScale(event: Event) {
  if (!editor.choice) return
  const id = (event.target as globalThis.HTMLSelectElement).value
  editor.choice = {
    mode: 'SELECTED',
    scaleId: id && id === scale.value?.id ? id : null,
    levelIndex: null,
  }
}
function selectLevel(event: Event) {
  if (!editor.choice) return
  const value = (event.target as globalThis.HTMLSelectElement).value
  const n = value === '' ? null : Number(value)
  editor.choice = {
    ...editor.choice,
    levelIndex: n !== null && scale.value?.levels.some((l) => l.index === n) ? n : null,
  }
}
function refresh() {
  if (!editor.busy) {
    editor.confirmed = false
    void available.reload()
  }
}
</script>
<template>
  <section class="form-card sport-settings-section" aria-labelledby="level-editor-title">
    <div class="sport-section-heading">
      <h2 id="level-editor-title">编辑私人自评水平</h2>
      <ElButton :disabled="editor.busy || editor.loading" @click="editor.requestRead"
        >重新读取自评水平</ElButton
      >
    </div>
    <FeedbackAlert :message="editor.feedback" :type="editor.saved ? 'success' : 'error'" />
    <div v-if="editor.discard" role="alert">
      <p>重读将放弃未保存选择，并核对保存结果。</p>
      <ElButton @click="editor.reload">确认重读自评水平</ElButton
      ><ElButton @click="editor.discard = false">保留水平选择</ElButton>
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
        data-testid="level-form"
        @submit.prevent="!unavailable && editor.save()"
      >
        <p>
          <strong>所属项目：{{ editor.data.sport.name }}</strong
          ><span v-if="!editor.data.sport.enabled">（已停用）</span
          ><span v-if="!editor.data.sportSelected">（已从运动意愿移除）</span>
        </p>
        <div class="level-saved" aria-label="已保存自评水平">
          <p v-if="!editor.data.selection">已保存：未填写。没有填写不代表最低等级。</p>
          <template v-else
            ><p>
              已保存：{{ editor.data.selection.level.name }}（{{
                editor.data.selection.level.code
              }}）。
            </p>
            <p>
              绑定量表：{{ editor.data.selection.scaleName }}（{{
                editor.data.selection.scaleCode
              }}）<span v-if="!editor.data.selection.scaleEnabled">，该版已停用</span>。
            </p></template
          >
        </div>
        <p>自评仅本人可见，不代表竞技认证或参赛资格，不会自动用于匹配、公开或入队。</p>
        <p v-if="!eligible" role="status">
          保留填写仍可查看。当前仅可清空为“未填写”；改选前请先恢复有效运动意愿。
        </p>
        <fieldset :disabled="editor.disabled">
          <legend>本次自评选择</legend>
          <label for="level-mode">填写状态</label
          ><select id="level-mode" :value="editor.choice.mode" @change="mode">
            <option v-for="(label, value) in modes" :key="value" :value="value">{{ label }}</option>
          </select>
          <template v-if="editor.choice.mode === 'SELECTED'">
            <div class="sport-section-heading level-catalog-heading">
              <h3>本人可选量表</h3>
              <ElButton :disabled="available.loading || editor.busy || !eligible" @click="refresh"
                >重新读取可选量表</ElButton
              >
            </div>
            <ReadState
              v-if="eligible"
              :loading="available.loading"
              :error="available.error"
              :status="available.status"
              @retry="refresh"
            >
              <template v-if="available.data"
                ><p v-if="!available.data.scale">
                  当前没有启用量表，不能保存已选等级；可保留旧填写或清空。
                </p>
                <template v-else>
                  <label for="level-scale">本次量表版本</label
                  ><select
                    id="level-scale"
                    :value="editor.choice.scaleId === scale?.id ? editor.choice.scaleId : ''"
                    @change="selectScale"
                  >
                    <option value="">请选择当前可用量表</option>
                    <option :value="available.data.scale.id">
                      {{ available.data.scale.name }}（{{ available.data.scale.code }}）
                    </option>
                  </select>
                  <label for="level-index">本次等级</label
                  ><select
                    id="level-index"
                    :disabled="editor.choice.scaleId !== scale?.id"
                    :value="
                      editor.choice.scaleId === scale?.id ? (editor.choice.levelIndex ?? '') : ''
                    "
                    @change="selectLevel"
                  >
                    <option value="">请选择明确等级</option>
                    <option v-for="l in available.data.scale.levels" :key="l.code" :value="l.index">
                      {{ l.name }}（{{ l.code }}）
                    </option>
                  </select>
                  <p>量表或等级均不自动代选。新版不会替换旧填写；选择第一项也须本人明确确认。</p>
                </template></template
              >
            </ReadState>
          </template>
          <p v-if="unavailable" role="status">
            本次量表、等级或项目状态尚不支持保存。请明确改选有效项，或清空为“未填写”；服务器会再次核对。
          </p>
          <p v-if="editor.dirty" role="status">有未保存的自评选择。</p>
          <label class="sport-check"
            ><input
              id="level-confirm"
              v-model="editor.confirmed"
              type="checkbox"
            />确认仅保存本项目的私人自评水平</label
          >
          <ElButton
            type="primary"
            native-type="submit"
            :disabled="!editor.canSave || unavailable"
            :loading="editor.busy"
            >保存自评水平</ElButton
          >
        </fieldset>
      </form>
    </ReadState>
  </section>
</template>
