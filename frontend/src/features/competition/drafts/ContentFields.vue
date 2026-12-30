<script setup lang="ts">
import type { CompetitionCategory, DraftContent } from './types'
const model = defineModel<DraftContent>({ required: true })
defineProps<{ categories: CompetitionCategory[]; disabled: boolean }>()
function changeEntryMode() {
  if (model.value.entryMode === 'INDIVIDUAL') {
    model.value.minMembers = 1
    model.value.maxMembers = 1
  }
  if (model.value.entryMode === 'UNKNOWN') {
    model.value.minMembers = null
    model.value.maxMembers = null
  }
}
</script>

<template>
  <fieldset class="draft-section" :disabled="disabled">
    <legend>赛事内容与参赛规则</legend>
    <div class="draft-grid">
      <label for="draft-title"
        >草稿标题 <span>*</span
        ><input id="draft-title" v-model="model.title" class="native-control" maxlength="160"
      /></label>
      <label for="draft-category"
        >竞赛分类 <span>*</span
        ><select id="draft-category" v-model="model.categoryCode" class="native-control">
          <option disabled value="">请选择分类</option>
          <option v-for="category in categories" :key="category.code" :value="category.code">
            {{ category.name }}
          </option>
        </select></label
      >
      <label for="draft-summary" class="draft-wide"
        >赛事简介<textarea
          id="draft-summary"
          v-model="model.summary"
          class="native-control"
          rows="4"
          maxlength="4000"
        ></textarea>
      </label>
      <label for="draft-eligibility" class="draft-wide"
        >参赛资格原文或说明<textarea
          id="draft-eligibility"
          v-model="model.eligibilityText"
          class="native-control"
          rows="3"
          maxlength="2000"
        ></textarea
        ><small>只记录来源说明，不判断或保证任何人符合资格。</small></label
      >
      <label for="draft-entry"
        >参赛方式<select
          id="draft-entry"
          v-model="model.entryMode"
          class="native-control"
          @change="changeEntryMode"
        >
          <option value="UNKNOWN">待核实</option>
          <option value="INDIVIDUAL">个人赛</option>
          <option value="TEAM">团队赛</option>
        </select></label
      >
      <div class="draft-counts">
        <label for="draft-min"
          >最少人数<input
            id="draft-min"
            v-model.number="model.minMembers"
            :disabled="model.entryMode !== 'TEAM'"
            type="number"
            min="1"
            max="100"
            step="1"
            class="native-control"
        /></label>
        <label for="draft-max"
          >最多人数<input
            id="draft-max"
            v-model.number="model.maxMembers"
            :disabled="model.entryMode !== 'TEAM'"
            type="number"
            min="1"
            max="100"
            step="1"
            class="native-control"
        /></label>
      </div>
      <label for="draft-location-mode"
        >举办方式<select
          id="draft-location-mode"
          v-model="model.locationMode"
          class="native-control"
        >
          <option value="UNKNOWN">待核实</option>
          <option value="ONLINE">线上</option>
          <option value="OFFLINE">线下</option>
          <option value="HYBRID">线上与线下</option>
        </select></label
      >
      <label for="draft-location"
        >举办地区或地点说明<input
          id="draft-location"
          v-model="model.locationText"
          class="native-control"
          maxlength="200"
        /><small>填写赛事举办信息，不填写个人精确位置。</small></label
      >
    </div>
  </fieldset>
</template>
