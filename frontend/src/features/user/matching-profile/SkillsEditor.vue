<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElButton } from 'element-plus'
import type { MatchingProfileForm, ProfileOptions } from './types'
const model = defineModel<MatchingProfileForm['skills']>({ required: true })
const props = defineProps<{ options: ProfileOptions; disabled: boolean }>()
const domain = ref('')
const choices = computed(() =>
  props.options.skills.filter((skill) => !domain.value || skill.domain === domain.value),
)
</script>

<template>
  <section class="matching-section" aria-labelledby="skills-heading">
    <div class="matching-section-heading">
      <div>
        <h2 id="skills-heading">技能档案</h2>
        <p>选择你愿意在合作中投入的技能，如实填写当前熟练度。所有技能均为本人自述。</p>
      </div>
      <span class="private-label">{{ model.length }} / 30 项</span>
    </div>
    <div class="field compact-field">
      <label for="skill-domain">浏览技能领域</label
      ><select id="skill-domain" v-model="domain" class="native-control" :disabled="disabled">
        <option value="">全部领域</option>
        <option v-for="option in options.domains" :key="option.code" :value="option.code">
          {{ option.label }}
        </option>
      </select>
    </div>
    <p v-if="!model.length" class="editor-empty">
      尚未填写技能。留空表示资料不足，不代表没有能力。
    </p>
    <div v-for="(item, index) in model" :key="index" class="skill-editor-row">
      <div class="field">
        <label :for="`skill-${index}`">技能 {{ index + 1 }}</label
        ><select
          :id="`skill-${index}`"
          v-model="item.skillId"
          class="native-control"
          :disabled="disabled"
        >
          <option value="">请选择技能</option>
          <option
            v-for="skill in options.skills.filter(
              (option) =>
                choices.some((choice) => choice.id === option.id) || option.id === item.skillId,
            )"
            :key="skill.id"
            :value="skill.id"
            :disabled="
              model.some(
                (selected, selectedIndex) =>
                  selectedIndex !== index && selected.skillId === skill.id,
              )
            "
          >
            {{ skill.name }}
          </option>
        </select>
      </div>
      <div class="field">
        <label :for="`skill-level-${index}`">熟练度 {{ index + 1 }}</label
        ><select
          :id="`skill-level-${index}`"
          v-model.number="item.level"
          class="native-control"
          :disabled="disabled"
        >
          <option v-for="level in options.levels" :key="level.value" :value="level.value">
            {{ level.label }}
          </option>
        </select>
      </div>
      <ElButton
        :disabled="disabled"
        :aria-label="`移除技能 ${index + 1}`"
        @click="model = model.filter((_, row) => row !== index)"
        >移除</ElButton
      >
    </div>
    <div class="editor-actions">
      <ElButton
        :disabled="
          disabled || model.length >= 30 || !options.skills.length || !options.levels.length
        "
        @click="model = [...model, { skillId: '', level: options.levels[0]!.value }]"
        >添加技能</ElButton
      ><span v-if="!options.skills.length" class="field-help">技能词典暂时为空，请稍后重试。</span
      ><span v-else class="field-help">切换浏览领域不会删除已经选好的技能。</span>
    </div>
  </section>
</template>
