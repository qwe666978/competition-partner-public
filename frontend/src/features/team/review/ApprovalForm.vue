<script setup lang="ts">
import { computed } from 'vue'
import { ElButton } from 'element-plus'
import type { RecruitmentApprovalInput } from './api'
const model = defineModel<RecruitmentApprovalInput>({ required: true })
const props = defineProps<{ disabled: boolean; busy: boolean }>()
const emit = defineEmits<{ submit: [input: RecruitmentApprovalInput] }>()
const valid = computed(
  () =>
    !!model.value.reason.trim() &&
    model.value.reason.trim().length <= 800 &&
    Object.values(model.value.checks).every((value) => value === true),
)
function submit() {
  if (props.disabled || props.busy || !valid.value) return
  emit('submit', { reason: model.value.reason.trim(), checks: { ...model.value.checks } })
}
</script>
<template>
  <form
    id="recruitment-approve-form"
    class="form-card team-content team-form recruitment-decision"
    @submit.prevent="submit"
  >
    <fieldset :disabled="disabled || busy">
      <legend>通过本次招募审核</legend>
      <p>请逐项完成实际人工审查。自动预检不代替人工判断，提交时服务器还会重新检查当前条件。</p>
      <label class="team-confirm"
        ><input
          v-model="model.checks.sourceChecked"
          type="checkbox"
        />我已人工核对官方来源和最新规则</label
      >
      <label class="team-confirm"
        ><input
          v-model="model.checks.eligibilityChecked"
          type="checkbox"
        />我已人工审查参赛资格说明</label
      >
      <label class="team-confirm"
        ><input
          v-model="model.checks.positionsChecked"
          type="checkbox"
        />我已人工核对岗位配置与人数规则</label
      >
      <label class="team-confirm"
        ><input
          v-model="model.checks.contentSafetyChecked"
          type="checkbox"
        />我已人工审查招募内容安全</label
      >
      <label for="recruitment-approve-reason">审核通过说明（最多800字符）</label>
      <textarea
        id="recruitment-approve-reason"
        v-model="model.reason"
        rows="4"
        maxlength="800"
        required
      />
      <p>通过后，已审内容将在满足当前公开条件时展示；不代表官方报名或主办方资格确认。</p>
      <ElButton
        type="primary"
        native-type="submit"
        :loading="busy"
        :disabled="disabled || busy || !valid"
        >保存审核通过</ElButton
      >
    </fieldset>
  </form>
</template>
