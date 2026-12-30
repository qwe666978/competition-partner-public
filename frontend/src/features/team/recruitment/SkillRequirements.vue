<script setup lang="ts">
import { esportsEnabled } from '../../release/features'
import type { SkillForm } from './form'
import type { SkillOption } from '../../user/matching-profile/types'
const model = defineModel<SkillForm[]>({ required: true })
const domains: Record<string, string> = {
  ACADEMIC: '学术知识',
  TECHNOLOGY: '科技创新',
  ENTREPRENEURSHIP: '创新创业',
  ARTS: '艺术设计',
  SPORTS: '体育竞技',
  ESPORTS: '电竞',
}
defineProps<{ options: SkillOption[]; prefix: string }>()
</script>
<template>
  <div class="skill-requirements">
    <p v-if="!model.length">暂未设置技能要求。空白不代表具备所有技能。</p>
    <fieldset v-for="(skill, index) in model" :key="index" class="skill-requirement">
      <legend>技能要求 {{ index + 1 }}</legend>
      <label :for="`${prefix}-skill-${index}`">技能</label
      ><select :id="`${prefix}-skill-${index}`" v-model="skill.skillId" required>
        <option value="">请选择技能</option>
        <option
          v-for="option in options.filter((skill) => esportsEnabled || skill.domain !== 'ESPORTS')"
          :key="option.id"
          :value="option.id"
        >
          {{ option.name }}（{{ domains[option.domain] ?? '其他领域' }}）
        </option>
      </select>
      <label :for="`${prefix}-level-${index}`">最低等级（1～5）</label
      ><input
        :id="`${prefix}-level-${index}`"
        v-model.number="skill.requiredLevel"
        type="number"
        min="1"
        max="5"
        step="1"
        required
      />
      <label :for="`${prefix}-importance-${index}`">重要度（1～10）</label
      ><input
        :id="`${prefix}-importance-${index}`"
        v-model.number="skill.importance"
        type="number"
        min="1"
        max="10"
        step="1"
        required
      />
      <label class="team-confirm"
        ><input v-model="skill.hardRequired" type="checkbox" />作为岗位硬要求</label
      ><button type="button" class="text-link" @click="model.splice(index, 1)">移除此技能</button>
    </fieldset>
    <button
      type="button"
      class="text-link"
      :disabled="model.length >= 20"
      @click="model.push({ skillId: '', requiredLevel: 1, importance: 1, hardRequired: false })"
    >
      添加技能要求
    </button>
  </div>
</template>
