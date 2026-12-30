<script setup lang="ts">
import { esportsEnabled } from '../../release/features'
import { nextTick, ref, watch } from 'vue'
import { discoveryApi } from '../../competition/discovery/api'
import { defaultFilters } from '../../competition/discovery/search'
import type { PublicItem } from '../../competition/discovery/types'
import { moderationApi } from '../../competition/moderation/api'
import { categories } from './api'

const props = defineProps<{ selected: string; disabled: boolean }>()
const emit = defineEmits<{ choose: [id: string, category: string] }>()
const open = ref(false)
const trigger = ref<HTMLElement>()
const searchInput = ref<HTMLInputElement>()
const keyword = ref('')
const title = ref('')
const loading = ref(false)
const error = ref('')
const page = ref(1)
const hasNext = ref(false)
const results = ref<PublicItem[]>([])
let request = 0
let appliedKeyword = ''

// 来自赛事页或书签时，编号只用于读取公开标题，不能当作资格依据。
watch(
  () => props.selected,
  async (id, _, cleanup) => {
    title.value = ''
    open.value = false
    request++
    if (!/^[1-9][0-9]{0,18}$/.test(id)) return
    let active = true
    cleanup(() => {
      active = false
    })
    try {
      const entry = await moderationApi.publicDetail(id)
      if (
        active &&
        entry.id === id &&
        entry.content.entryMode === 'TEAM' &&
        Object.hasOwn(categories, entry.content.categoryCode) &&
        (entry.content.categoryCode !== 'ESPORTS' || esportsEnabled.value)
      ) {
        title.value = entry.content.title
      }
    } catch {
      // 该条已下架或网络中断时，仍允许清除筛选，不能展示旧标题。
    }
  },
  { immediate: true },
)

async function find(next = 1) {
  if (!open.value || props.disabled) return
  // 输入新词时回到第一页，避免用新条件请求旧分页。
  const current = keyword.value.trim()
  if (current !== appliedKeyword) next = 1
  appliedKeyword = current
  const ticket = ++request
  loading.value = true
  error.value = ''
  results.value = []
  hasNext.value = false
  page.value = next
  try {
    const result = await discoveryApi.list(
      { ...defaultFilters(), page: next, entryMode: 'TEAM', q: current },
      10,
    )
    if (ticket !== request) return
    results.value = result.items.filter(
      (row) =>
        row.entryMode === 'TEAM' &&
        Object.hasOwn(categories, row.categoryCode) &&
        (row.categoryCode !== 'ESPORTS' || esportsEnabled.value),
    )
    hasNext.value = next * result.size < result.total
  } catch {
    if (ticket === request) error.value = '赛事读取失败，请重新搜索。'
  } finally {
    if (ticket === request) loading.value = false
  }
}
function close() {
  if (!open.value) return
  open.value = false
  request++
  trigger.value?.focus()
}
async function toggle() {
  if (open.value) return close()
  open.value = true
  keyword.value = ''
  void find()
  await nextTick()
  searchInput.value?.focus()
}
function select(item?: PublicItem) {
  if (props.disabled) return
  close()
  emit('choose', item?.id ?? '', item?.categoryCode ?? '')
}
</script>

<template>
  <section class="competition-picker" aria-label="推荐赛事筛选" @keydown.esc="close">
    <span>赛事与赛道</span>
    <div class="picker-actions">
      <button
        ref="trigger"
        type="button"
        class="picker-toggle"
        :aria-expanded="open"
        :aria-controls="open ? 'competition-choices' : undefined"
        :disabled="disabled"
        :title="title"
        @click="toggle"
      >
        <span>{{
          open ? '收起赛事选择' : title || (selected ? '已限定赛道，重新选择' : '按名称查找赛事')
        }}</span>
      </button>
      <button v-if="selected" type="button" :disabled="disabled" @click="select()">清除赛事</button>
    </div>
  </section>
  <!-- 结果单独占用一行，标题和届次都可以换行，不继承筛选栏控件高度。 -->
  <section
    v-if="open"
    id="competition-choices"
    class="picker-results"
    aria-label="可选择的团队赛事"
    @keydown.esc.stop.prevent="close"
  >
    <form role="search" aria-label="查找团队赛事" @submit.prevent="find()">
      <input
        ref="searchInput"
        v-model="keyword"
        aria-label="赛事名称"
        maxlength="100"
        type="search"
        placeholder="输入赛事名称或关键词"
      />
      <button type="submit" :disabled="loading || disabled">搜索</button>
      <span v-if="!loading && !error && results.length" role="status"
        >第 {{ page }} 页 · 本页 {{ results.length }} 项</span
      >
    </form>
    <p role="status" v-if="loading">正在查找已审团队赛事…</p>
    <p role="alert" v-else-if="error">{{ error }}</p>
    <p v-else-if="!results.length" role="status">
      本页没有支持推荐的团队赛事。可更换关键词或清空后再搜索。
    </p>
    <ul v-else aria-label="赛事与赛道搜索结果">
      <li v-for="row in results" :key="row.id">
        <button
          type="button"
          class="picker-option"
          :aria-current="row.id === selected ? 'true' : undefined"
          :disabled="disabled"
          @click="select(row)"
        >
          <strong>{{ row.title }}</strong>
          <span class="picker-scope">{{
            [row.editionName, row.scopeName].filter(Boolean).join(' · ')
          }}</span>
          <span class="picker-category">{{
            categories[row.categoryCode as keyof typeof categories]
          }}</span>
        </button>
      </li>
    </ul>
    <div v-if="!loading && (page > 1 || hasNext)" class="picker-pages">
      <button v-if="page > 1" type="button" :disabled="disabled" @click="find(page - 1)">
        上一页赛事
      </button>
      <button v-if="hasNext" type="button" :disabled="disabled" @click="find(page + 1)">
        下一页赛事
      </button>
    </div>
  </section>
</template>

<style scoped>
.competition-picker {
  display: grid;
  gap: 6px;
  min-width: 0;
}
.picker-actions,
form,
.picker-pages {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}
input,
button {
  font: inherit;
  color: var(--ink);
}
input,
.picker-actions button,
form button,
.picker-pages button {
  min-height: 42px;
  border: 1px solid #c9d4e6;
  border-radius: 7px;
  background: white;
  padding: 8px 12px;
}
button:not(:disabled) {
  cursor: pointer;
}
button:disabled {
  color: #64738a;
  cursor: wait;
}
button:hover:not(:disabled) {
  background: #f2f6ff;
}
.picker-actions button + button,
.picker-pages button {
  color: var(--brand);
  white-space: nowrap;
}
.picker-toggle,
input {
  flex: 1;
  min-width: 0;
}
.picker-toggle {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  text-align: left;
}
.picker-toggle span {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.picker-toggle::after {
  content: '';
  width: 7px;
  height: 7px;
  border: solid currentColor;
  border-width: 0 1.5px 1.5px 0;
  flex: none;
  transform: translateY(-2px) rotate(45deg);
}
.picker-toggle[aria-expanded='true'] {
  color: var(--brand);
  border-color: var(--brand);
}
.picker-toggle[aria-expanded='true']::after {
  transform: translateY(2px) rotate(225deg);
}
.picker-results {
  grid-column: 1 / -1;
  grid-row: 2;
  min-width: 0;
  background: var(--surface, white);
  border: 1px solid var(--line);
  border-radius: 12px;
}
form {
  padding: 14px 16px;
}
input {
  max-width: 540px;
}
input::placeholder {
  color: #586983;
}
input:focus-visible {
  outline: 2px solid var(--brand);
  outline-offset: 1px;
}
form button:not(:disabled) {
  background: var(--brand);
  border-color: var(--brand);
  color: white;
  padding-inline: 20px;
}
form button:hover:not(:disabled) {
  background: #223eb6;
}
form span {
  margin-left: auto;
  font-size: 13px;
  color: #50627d;
}
.picker-results p {
  padding: 8px 16px 20px;
  margin: 0;
  color: #50627d;
}
.picker-results [role='alert'] {
  color: #a32c2c;
}
ul {
  list-style: none;
  margin: 0;
  padding: 0;
  max-height: clamp(360px, 50vh, 520px);
  overflow-y: auto;
  scroll-padding-block: 4px;
  scrollbar-gutter: stable;
  scrollbar-color: #adbcd1 transparent;
}
.picker-option {
  display: grid;
  grid-template-columns: minmax(0, 1.6fr) minmax(0, 1fr) 6em;
  gap: 18px;
  align-items: center;
  width: 100%;
  height: auto;
  min-height: 54px;
  padding: 13px 16px;
  border: 0;
  border-top: 1px solid var(--line);
  background: transparent;
  text-align: left;
  white-space: normal;
  overflow-wrap: anywhere;
  line-height: 1.6;
}
.picker-option strong {
  font-weight: 600;
}
.picker-scope,
.picker-category {
  font-size: 13px;
  color: #4a5e79;
}
.picker-category {
  text-align: right;
}
.picker-option[aria-current='true'] {
  background: #edf2ff;
  color: var(--brand);
}
.picker-option:focus-visible {
  outline-offset: -3px;
}
.picker-pages {
  padding: 10px 16px;
  border-top: 1px solid var(--line);
  justify-content: end;
}
@container (max-width: 760px) {
  .picker-results {
    grid-row: 3;
  }
  .picker-option {
    grid-template-columns: minmax(0, 1fr) auto;
    gap: 4px 14px;
  }
  .picker-option strong {
    grid-column: 1 / -1;
  }
  ul {
    max-height: clamp(390px, 60vh, 560px);
  }
}
</style>
