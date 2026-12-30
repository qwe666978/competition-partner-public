<script setup lang="ts">
import { ref, watch } from 'vue'
import { boundValue, calendarValue, nextDays, preciseBound } from './deadlines'

const from = defineModel<string>('from', { required: true })
const before = defineModel<string>('before', { required: true })
const precise = ref(false)
watch(
  [from, before],
  ([a, b]) => {
    if (!a && !b) precise.value = false
    else if (preciseBound(a) || preciseBound(b)) precise.value = true
  },
  { immediate: true },
)

function change(event: Event, upper: boolean) {
  const value = (event.target as HTMLInputElement).value
  const result = boundValue(value, upper, precise.value)
  if (upper) before.value = result
  else from.value = result
}
function toggle() {
  if (precise.value) {
    from.value = boundValue(calendarValue(from.value, false, false), false, false)
    before.value = boundValue(calendarValue(before.value, true, false), true, false)
  }
  precise.value = !precise.value
}
function preset(days: 7 | 30) {
  precise.value = true
  const interval = nextDays(days)
  from.value = interval[0]
  before.value = interval[1]
}
function clear() {
  from.value = ''
  before.value = ''
  precise.value = false
}
</script>
<template>
  <fieldset class="deadline-range">
    <legend>报名截止范围（北京时间）</legend>
    <div class="quick-range">
      <button type="button" @click="preset(7)">未来 7 天</button>
      <button type="button" @click="preset(30)">未来 30 天</button>
      <button type="button" :disabled="!from && !before" @click="clear">清空时间</button>
      <button type="button" :aria-pressed="precise" @click="toggle">
        {{ precise ? '改为整天' : '精确到时间' }}
      </button>
    </div>
    <label
      >{{ precise ? '从（含）' : '开始日期（含）' }}
      <input
        :type="precise ? 'datetime-local' : 'date'"
        :step="precise ? 1 : undefined"
        :value="calendarValue(from, false, precise)"
        @change="change($event, false)"
      />
    </label>
    <label
      >{{ precise ? '到（不含）' : '结束日期（含）' }}
      <input
        :type="precise ? 'datetime-local' : 'date'"
        :step="precise ? 1 : undefined"
        :value="calendarValue(before, true, precise)"
        @change="change($event, true)"
      />
    </label>
  </fieldset>
</template>
<style scoped>
.deadline-range {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  grid-column: 1 / -1;
  align-items: end;
  gap: 18px;
  border: 0;
  padding: 0;
  margin: 0;
  min-width: 0;
}
legend {
  font-weight: 600;
  padding: 0;
  margin-bottom: 8px;
}
.quick-range {
  display: flex;
  gap: 5px 12px;
  flex-wrap: wrap;
  align-items: center;
  min-height: 44px;
}
/* 窗口变窄时，快捷选项留在同一排，两个日期框平分下一排。 */
@container (max-width: 1010px) {
  .deadline-range {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 10px 18px;
  }
  .quick-range {
    grid-column: 1 / -1;
    min-height: 0;
    gap: 6px 22px;
  }
  legend {
    margin-bottom: 0;
  }
}
button {
  background: transparent;
  border: 0;
  padding: 4px 0;
  font: inherit;
  font-size: 14px;
  color: var(--brand);
  cursor: pointer;
}
button:disabled {
  color: var(--description);
  opacity: 0.7;
  cursor: default;
}
button:enabled:hover {
  text-decoration: underline;
}
</style>
