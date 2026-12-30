<script setup lang="ts">
import { ElButton } from 'element-plus'
import type { EditableAvailability } from './types'
import { formatMinute, parseMinute } from './validation'
const model = defineModel<EditableAvailability[]>({ required: true })
defineProps<{ disabled: boolean }>()
const weekdays = ['周一', '周二', '周三', '周四', '周五', '周六', '周日']
function updateTime(index: number, field: 'startMinute' | 'endMinute', event: Event) {
  model.value[index]![field] = parseMinute((event.target as HTMLInputElement).value)
}
function updateDate(index: number, field: 'validFrom' | 'validTo', event: Event) {
  model.value[index]![field] = (event.target as HTMLInputElement).value || null
}
</script>

<template>
  <section class="matching-section" aria-labelledby="availability-heading">
    <div class="matching-section-heading">
      <div>
        <h2 id="availability-heading">每周可合作时间</h2>
        <p>填写可共同投入的具体时段。跨日请分成两段：前一天结束于 24:00，后一天从 00:00 开始。</p>
      </div>
      <span class="private-label">{{ model.length }} / 28 段</span>
    </div>
    <p v-if="!model.length" class="editor-empty">尚未填写时间，不会被视为随时有空。</p>
    <fieldset
      v-for="(slot, index) in model"
      :key="index"
      class="availability-row"
      :disabled="disabled"
    >
      <legend>时段 {{ index + 1 }}</legend>
      <div class="time-row">
        <div class="field">
          <label :for="`weekday-${index}`">星期 {{ index + 1 }}</label
          ><select :id="`weekday-${index}`" v-model.number="slot.weekday" class="native-control">
            <option v-for="(day, dayIndex) in weekdays" :key="day" :value="dayIndex + 1">
              {{ day }}
            </option>
          </select>
        </div>
        <div class="field">
          <label :for="`start-${index}`">开始时间 {{ index + 1 }}</label
          ><input
            :id="`start-${index}`"
            type="time"
            class="native-control"
            :value="formatMinute(slot.startMinute)"
            @input="updateTime(index, 'startMinute', $event)"
          />
        </div>
        <div class="field">
          <label :for="`end-${index}`">结束时间 {{ index + 1 }}</label
          ><input
            :id="`end-${index}`"
            type="time"
            class="native-control"
            :disabled="slot.endMinute === 1440"
            :value="slot.endMinute === 1440 ? '' : formatMinute(slot.endMinute)"
            @input="updateTime(index, 'endMinute', $event)"
          /><label class="inline-check"
            ><input
              type="checkbox"
              :checked="slot.endMinute === 1440"
              @change="slot.endMinute = ($event.target as HTMLInputElement).checked ? 1440 : null"
            />结束于当天 24:00</label
          >
        </div>
      </div>
      <div class="date-row">
        <div class="field">
          <label :for="`valid-from-${index}`"
            >有效开始日期 {{ index + 1 }} <span class="optional">选填</span></label
          ><input
            :id="`valid-from-${index}`"
            type="date"
            class="native-control"
            :value="slot.validFrom ?? ''"
            @input="updateDate(index, 'validFrom', $event)"
          />
        </div>
        <div class="field">
          <label :for="`valid-to-${index}`"
            >有效结束日期 {{ index + 1 }} <span class="optional">选填</span></label
          ><input
            :id="`valid-to-${index}`"
            type="date"
            class="native-control"
            :value="slot.validTo ?? ''"
            @input="updateDate(index, 'validTo', $event)"
          />
        </div>
        <ElButton
          :disabled="disabled"
          :aria-label="`移除时段 ${index + 1}`"
          @click="model = model.filter((_, row) => row !== index)"
          >移除时段</ElButton
        >
      </div>
    </fieldset>
    <div class="editor-actions">
      <ElButton
        :disabled="disabled || model.length >= 28"
        @click="
          model = [
            ...model,
            { weekday: 1, startMinute: null, endMinute: null, validFrom: null, validTo: null },
          ]
        "
        >添加时段</ElButton
      ><span class="field-help">日期留空表示该方向不限日期；相邻时段允许，重叠时段须调整。</span>
    </div>
  </section>
</template>
