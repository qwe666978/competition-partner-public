<script setup lang="ts">
import { ref } from 'vue'
import { ElButton } from 'element-plus'
import type { LeadDecision } from './types'
const props = defineProps<{ version: number; busy: boolean; disabled: boolean }>()
const emit = defineEmits<{ submit: [body: LeadDecision] }>()
const outcome = ref<'RESOLVED' | 'REJECTED'>('REJECTED'),
  scope = ref(''),
  note = ref('')
</script>
<template>
  <form
    class="lead-form"
    @submit.prevent="
      emit('submit', {
        expectedVersion: props.version,
        outcome,
        resolvedScopeId: outcome === 'RESOLVED' ? scope : null,
        resolutionNote: note,
      })
    "
  >
    <h2>处理结果</h2>
    <p>关联前请人工核对来源，并使用已经审核公开的赛事编号。此操作不会新建、发布或认证赛事。</p>
    <fieldset :disabled="busy || disabled">
      <label for="lead-outcome">处理方式</label>
      <select id="lead-outcome" v-model="outcome">
        <option value="REJECTED">未采纳</option>
        <option value="RESOLVED">关联已公开赛事</option>
      </select>
      <template v-if="outcome === 'RESOLVED'"
        ><label for="lead-scope">已公开赛事编号</label
        ><input
          id="lead-scope"
          v-model="scope"
          required
          pattern="[1-9][0-9]{0,18}"
          inputmode="numeric"
      /></template>
      <label for="lead-resolution">处理说明（提交者可见）</label>
      <textarea id="lead-resolution" v-model="note" required maxlength="1000" rows="4" />
      <ElButton type="primary" native-type="submit" :loading="busy" :disabled="disabled"
        >确认处理</ElButton
      >
    </fieldset>
  </form>
</template>
