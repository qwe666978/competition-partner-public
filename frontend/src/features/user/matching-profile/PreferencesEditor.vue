<script setup lang="ts">
import type { MatchingProfileForm, ProfileOptions } from './types'
const model = defineModel<MatchingProfileForm>({ required: true })
defineProps<{ options: ProfileOptions; disabled: boolean }>()
</script>

<template>
  <section class="matching-section" aria-labelledby="preferences-heading">
    <div class="matching-section-heading">
      <div>
        <h2 id="preferences-heading">合作偏好</h2>
        <p>选填的资料可以留空。尚未填写的偏好不会被当作“完全一致”。</p>
      </div>
    </div>
    <div class="form-row">
      <div class="field">
        <label for="time-zone">时区</label
        ><input
          id="time-zone"
          v-model="model.timeZone"
          class="native-control"
          :disabled="disabled"
          maxlength="64"
          placeholder="Asia/Shanghai"
        /><small class="field-help"
          >所有每周时段均按此时区理解，例如中国时间填 Asia/Shanghai。</small
        >
      </div>
      <div class="field">
        <label for="cooperation-mode">合作方式</label
        ><select
          id="cooperation-mode"
          v-model="model.cooperationMode"
          class="native-control"
          :disabled="disabled"
        >
          <option :value="null">暂未填写</option>
          <option
            v-for="option in options.cooperationModes"
            :key="option.code"
            :value="option.code"
          >
            {{ option.label }}
          </option>
        </select>
      </div>
    </div>
    <fieldset class="preference-options" :disabled="disabled">
      <legend>合作目标 <span class="optional">可多选</span></legend>
      <label v-for="option in options.goals" :key="option.code" class="choice-label"
        ><input v-model="model.goals" type="checkbox" :value="option.code" />{{
          option.label
        }}</label
      >
    </fieldset>
    <fieldset class="preference-options" :disabled="disabled">
      <legend>合作习惯 <span class="optional">可多选</span></legend>
      <label
        v-for="option in options.cooperationPreferences"
        :key="option.code"
        class="choice-label"
        ><input v-model="model.cooperationPreferences" type="checkbox" :value="option.code" />{{
          option.label
        }}</label
      >
    </fieldset>
  </section>
</template>
