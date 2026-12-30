<script setup lang="ts">
import type { DraftIdentity } from './types'
const model = defineModel<DraftIdentity>({ required: true })
defineProps<{ disabled: boolean; existing: boolean }>()
</script>

<template>
  <fieldset class="draft-section" :disabled="disabled || existing">
    <legend>系列、届次与赛道</legend>
    <p class="draft-hint">
      同系列可包含多届赛事，每届可有多个赛道。创建后本轮暂不支持更改这些信息。
    </p>
    <div class="draft-grid">
      <label for="draft-series"
        >赛事系列名称 <span>*</span
        ><input id="draft-series" v-model="model.seriesName" class="native-control" maxlength="160"
      /></label>
      <label for="draft-organizer"
        >主办方名称 <span>*</span
        ><input
          id="draft-organizer"
          v-model="model.organizer"
          class="native-control"
          maxlength="160"
      /></label>
      <label for="draft-edition-code"
        >届次代码 <span>*</span
        ><input
          id="draft-edition-code"
          v-model="model.editionCode"
          class="native-control"
          maxlength="40"
          placeholder="例如2026，区分大小写"
      /></label>
      <label for="draft-edition-name"
        >届次名称 <span>*</span
        ><input
          id="draft-edition-name"
          v-model="model.editionName"
          class="native-control"
          maxlength="100"
          placeholder="例如2026届"
      /></label>
      <label for="draft-scope-code"
        >赛道代码 <span>*</span
        ><input
          id="draft-scope-code"
          v-model="model.scopeCode"
          class="native-control"
          maxlength="40"
        /><small>无赛道时保留MAIN；有赛道可填英文或数字代码。</small></label
      >
      <label for="draft-scope-name"
        >赛道名称<input
          id="draft-scope-name"
          v-model="model.scopeName"
          class="native-control"
          maxlength="100"
          placeholder="无赛道时留空"
      /></label>
    </div>
  </fieldset>
</template>
