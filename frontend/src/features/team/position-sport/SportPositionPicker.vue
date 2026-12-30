<script setup lang="ts">
import { ref, watch, onBeforeUnmount } from 'vue'
import { positionSettingsApi } from '../../user/sport-positions/api'
import { errorMessage } from '../../../api/http'
import type { SportItem } from '../sport/model'
const props = defineProps<{
  sport: string
  modelValue: string[]
  known: SportItem[]
  unavailable: string[]
  disabled: boolean
}>()
const emit = defineEmits<{ 'update:modelValue': [string[]] }>()
const keyword = ref(''),
  page = ref(1),
  total = ref(0),
  items = ref<SportItem[]>([]),
  busy = ref(false),
  error = ref(''),
  loaded = ref(false)
const names = new Map<string, string>()
let generation = 0
watch(keyword, () => {
  generation++
  loaded.value = false
  items.value = []
  error.value = ''
  busy.value = false
})
onBeforeUnmount(() => generation++)
function name(id: string) {
  const city = props.known.find((c) => c.id === id)
  return city ? city.name : (names.get(id) ?? `运动位置编号 ${id}`)
}
async function load(next = 1) {
  const g = ++generation
  busy.value = true
  error.value = ''
  loaded.value = false
  items.value = []
  try {
    const r = await positionSettingsApi.catalog(props.sport, next, keyword.value.trim())
    if (g !== generation) return
    page.value = next
    items.value = r.items.map((p) => ({ ...p, enabled: true }))
    total.value = r.total
    r.items.forEach((c) => names.set(c.id, c.name))
    loaded.value = true
  } catch (e) {
    if (g === generation) error.value = errorMessage(e)
  } finally {
    if (g === generation) busy.value = false
  }
}
function toggle(id: string) {
  if (props.disabled) return
  if (props.modelValue.includes(id))
    emit(
      'update:modelValue',
      props.modelValue.filter((v) => v !== id),
    )
  else if (props.modelValue.length < 5) emit('update:modelValue', [...props.modelValue, id])
}
</script>
<template>
  <div>
    <p>已选择 {{ modelValue.length }}/5 个运动位置；正式词典由管理员人工维护。</p>
    <ul>
      <li v-for="id in modelValue" :key="id">
        {{ name(id) }} <strong v-if="unavailable.includes(id)">已停用，须移除</strong>
        <button type="button" :disabled="disabled" @click="toggle(id)">移除 {{ name(id) }}</button>
      </li>
    </ul>
    <label
      >搜索启用运动位置
      <input v-model="keyword" maxlength="60" :disabled="disabled" @keydown.enter.prevent="load(1)"
    /></label>
    <button type="button" :disabled="disabled || busy" @click="load(1)">查询运动位置</button>
    <p v-if="busy" role="status">正在读取运动位置…</p>
    <p v-if="error" role="alert">
      {{ error }}
      <button type="button" :disabled="disabled || busy" @click="load(page)">
        重试运动位置查询
      </button>
    </p>
    <p v-if="loaded && !items.length" role="status">
      没有可选运动位置；可能尚未录入或没有符合搜索条件的启用项。
    </p>
    <label v-for="city in items" :key="city.id" style="display: block"
      ><input
        type="checkbox"
        :checked="modelValue.includes(city.id)"
        :disabled="disabled || (!modelValue.includes(city.id) && modelValue.length >= 5)"
        @change="toggle(city.id)"
      />{{ city.name }}</label
    >
    <template v-if="loaded"
      ><p>第 {{ page }} 页，共 {{ total }} 项</p>
      <button type="button" :disabled="disabled || busy || page <= 1" @click="load(page - 1)">
        上一页运动位置</button
      ><button
        type="button"
        :disabled="disabled || busy || page * 20 >= total"
        @click="load(page + 1)"
      >
        下一页运动位置
      </button></template
    >
  </div>
</template>
