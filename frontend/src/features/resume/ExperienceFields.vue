<script setup lang="ts">
import { computed } from 'vue'
import { esportsEnabled } from '../release/features'
import { domains, type ExperienceInput } from './model'
const selectableDomains = computed(() =>
  Object.fromEntries(
    Object.entries(domains).filter(([code]) => esportsEnabled.value || code !== 'ESPORTS'),
  ),
)
const form = defineModel<ExperienceInput>({ required: true })
</script>
<template>
  <label for="experience-title"
    >经历标题（必填，最多100字）<input
      id="experience-title"
      v-model="form.title"
      class="native-control"
      required
  /></label>
  <label for="experience-domain"
    >竞赛领域（必选）<select
      id="experience-domain"
      v-model="form.categoryCode"
      class="native-control"
      required
    >
      <option value="" disabled>请选择领域</option>
      <option v-for="(name, code) in selectableDomains" :key="code" :value="code">
        {{ name }}
      </option>
    </select></label
  >
  <div class="resume-dates">
    <label for="experience-start"
      >开始日期（可选）<input
        id="experience-start"
        v-model="form.startDate"
        class="native-control"
        type="date"
        min="1000-01-01"
        max="9999-12-31" /></label
    ><label for="experience-end"
      >结束日期（可选）<input
        id="experience-end"
        v-model="form.endDate"
        class="native-control"
        type="date"
        min="1000-01-01"
        max="9999-12-31"
    /></label>
  </div>
  <label for="experience-role"
    >担任角色（可选，最多200字）<textarea
      id="experience-role"
      v-model="form.roleText"
      class="native-control"
      rows="2"
    />
  </label>
  <label for="experience-result"
    >成果说明（可选，最多2000字）<textarea
      id="experience-result"
      v-model="form.resultText"
      class="native-control"
      rows="5"
    />
  </label>
</template>
