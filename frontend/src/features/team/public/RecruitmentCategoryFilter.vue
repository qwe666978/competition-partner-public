<script setup lang="ts">
import { computed } from 'vue'
import { ElButton } from 'element-plus'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { categoryCatalogApi } from './categoryCatalogApi'
const props = defineProps<{ modelValue?: string }>()
const emit = defineEmits<{ 'update:modelValue': [value: string] }>()
const { data, loading, error, reload } = usePageRead(() => categoryCatalogApi.list())
const options = computed(() => (error.value ? [] : (data.value ?? [])))
const missing = computed(
  () => !!props.modelValue && !options.value.some((category) => category.code === props.modelValue),
)
function change(event: Event) {
  const target = event.target
  if (target && 'value' in target && typeof target.value === 'string')
    emit('update:modelValue', target.value)
}
</script>
<template>
  <div class="recruitment-category-field">
    <label for="recruitment-category">赛事分类</label>
    <select
      id="recruitment-category"
      :value="modelValue ?? ''"
      :disabled="loading"
      aria-describedby="recruitment-category-help"
      @change="change"
    >
      <option value="">全部分类</option>
      <option v-if="missing" :value="modelValue">
        分类编码 {{ modelValue }}（当前字典未提供）
      </option>
      <option v-for="category in options" :key="category.code" :value="category.code">
        {{ category.name }}
      </option>
    </select>
    <p id="recruitment-category-help">按来源赛事当前已审分类查找，不表示你满足该领域的参赛资格。</p>
    <p v-if="loading" role="status">正在读取分类字典…</p>
    <p v-else-if="error" role="alert">
      分类字典暂不可用：{{ error }}。已选编码保留，可重试或选择“全部分类”清除。
    </p>
    <p v-else-if="missing" role="status">
      已选编码不在当前字典中，可能已停用。后端可能拒绝查询，可选择“全部分类”清除。
    </p>
    <p v-else-if="!options.length" role="status">当前没有启用的赛事分类。</p>
    <ElButton native-type="button" :disabled="loading" @click="reload">重新读取分类</ElButton>
  </div>
</template>
