<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElButton } from 'element-plus'
import type { ReviewChecks } from './types'
const props = defineProps<{ disabled: boolean; busy: boolean; version: number }>()
const emit = defineEmits<{ approve: [checks: ReviewChecks]; reject: [reason: string] }>()
const checks = ref<ReviewChecks>({
  sourceChecked: false,
  eligibilityChecked: false,
  rulesAndDatesChecked: false,
  domainsChecked: false,
  duplicatesChecked: false,
})
const reason = ref('')
const allChecked = computed(() => Object.values(checks.value).every(Boolean))
watch(
  () => props.version,
  () => {
    for (const key of Object.keys(checks.value) as (keyof ReviewChecks)[]) checks.value[key] = false
    reason.value = ''
  },
)
const labels: { key: keyof ReviewChecks; label: string }[] = [
  { key: 'sourceChecked', label: '已人工核对公告来源与主办方' },
  { key: 'eligibilityChecked', label: '已核对参赛资格原文' },
  { key: 'rulesAndDatesChecked', label: '已核对日期、人数和参赛规则（未知项已明确）' },
  { key: 'domainsChecked', label: '已核对目标域名及必要跳转链，不是内部目标' },
  { key: 'duplicatesChecked', label: '已检查是否存在重复赛事投稿' },
]
</script>
<template>
  <section class="review-decision">
    <h2>人工核对与处理</h2>
    <p>逐项完成核对后才能通过。勾选是你对本次人工核对的声明，系统不会替你访问或验证来源。</p>
    <fieldset :disabled="disabled || busy" class="review-checks">
      <legend class="sr-only">人工核对清单</legend>
      <label v-for="item in labels" :key="item.key"
        ><input v-model="checks[item.key]" type="checkbox" />{{ item.label }}</label
      >
    </fieldset>
    <ElButton
      type="primary"
      :loading="busy"
      :disabled="disabled || !allChecked"
      @click="emit('approve', { ...checks })"
      >通过审核并公开</ElButton
    >
    <label for="review-reason" class="review-reason-label"
      >驳回理由（1～1000字）<textarea
        id="review-reason"
        v-model="reason"
        class="native-control"
        rows="3"
        maxlength="1000"
        :disabled="disabled || busy"
      ></textarea>
    </label>
    <ElButton
      :loading="busy"
      :disabled="disabled || !reason.trim()"
      @click="emit('reject', reason.trim())"
      >驳回此版本</ElButton
    >
  </section>
</template>
