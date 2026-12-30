<script setup lang="ts">
import { computed } from 'vue'
import { isMatchingTags, goalLabels, preferenceLabels } from './tags'
import './matching-tags.css'
const props = defineProps<{ matching: unknown }>()
const tags = computed(() => (isMatchingTags(props.matching) ? props.matching : null))
</script>
<template>
  <section class="matching-tags-snapshot" aria-label="该次提交的合作目标与偏好">
    <h3>该次提交的合作目标与偏好</h3>
    <p>以下是送审时冻结的选择，不随当前私有草稿变化，不表示匹配分数。</p>
    <p v-if="!tags" role="alert">
      结构化目标与偏好未能读取，不能按未填写处理。请重新读取完整快照。
    </p>
    <template v-else>
      <p>
        结构化合作目标：{{
          tags.goals.length
            ? tags.goals.map((code) => goalLabels[code]).join('、')
            : '未填写 / 未知'
        }}
      </p>
      <p>
        结构化合作偏好：{{
          tags.cooperationPreferences.length
            ? tags.cooperationPreferences.map((code) => preferenceLabels[code]).join('、')
            : '未填写 / 未知'
        }}
      </p>
    </template>
  </section>
</template>
