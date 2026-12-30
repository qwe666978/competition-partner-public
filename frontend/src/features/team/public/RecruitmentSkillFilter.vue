<script setup lang="ts">
import { esportsEnabled } from '../../release/features'
import { computed } from 'vue'
import { ElButton } from 'element-plus'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { skillCatalogApi } from './skillCatalogApi'
const props = defineProps<{ modelValue?: string }>()
const emit = defineEmits<{ 'update:modelValue': [value: string] }>()
const domains: Record<string, string> = {
  ACADEMIC: '学术知识',
  TECHNOLOGY: '科技创新',
  ENTREPRENEURSHIP: '创新创业',
  ARTS: '艺术设计',
  SPORTS: '体育竞技',
  ESPORTS: '电竞',
}
const { data, loading, error, reload } = usePageRead(() => skillCatalogApi.list())
const options = computed(() =>
  error.value
    ? []
    : (data.value ?? []).filter((skill) => esportsEnabled.value || skill.domain !== 'ESPORTS'),
)
const missing = computed(
  () => !!props.modelValue && !options.value.some((skill) => skill.id === props.modelValue),
)
function change(event: Event) {
  const target = event.target
  if (target && 'value' in target && typeof target.value === 'string')
    emit('update:modelValue', target.value)
}
</script>
<template>
  <div class="recruitment-skill-field">
    <label for="recruitment-skill">技能需求标签</label>
    <select
      id="recruitment-skill"
      :value="modelValue ?? ''"
      :disabled="loading"
      aria-describedby="recruitment-skill-help"
      @change="change"
    >
      <option value="">全部技能标签</option>
      <option v-if="missing" :value="modelValue">
        技能编号 {{ modelValue }}（当前字典未提供）
      </option>
      <option v-for="skill in options" :key="skill.id" :value="skill.id">
        {{ skill.name }} · {{ domains[skill.domain] ?? '其他领域' }}
      </option>
    </select>
    <p id="recruitment-skill-help">
      按招募的已审需求标签查找，不表示你的技能达标。与岗位名称组合时须命中同一岗位。
    </p>
    <p v-if="loading" role="status">正在读取技能字典…</p>
    <p v-else-if="error" role="alert">
      技能字典暂不可用：{{ error }}。已选编号保留，其他条件仍可使用。
    </p>
    <p v-else-if="missing" role="status">
      已选编号不在当前启用字典中，可能已停用。条件不会自动删除，可选择“全部技能标签”清除。
    </p>
    <p v-else-if="!options.length" role="status">当前没有启用的技能标签。</p>
    <ElButton native-type="button" :disabled="loading" @click="reload">重新读取技能</ElButton>
  </div>
</template>
