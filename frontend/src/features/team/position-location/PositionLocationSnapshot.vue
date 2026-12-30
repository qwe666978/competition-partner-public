<script setup lang="ts">
import { computed } from 'vue'
import { isLocationRequirement } from './model'
const props = defineProps<{ requirement: unknown }>()
const rule = computed(() => (isLocationRequirement(props.requirement) ? props.requirement : null))
</script>
<template>
  <div class="position-location-snapshot">
    <p v-if="!rule" role="alert">
      地点条件未能完整读取，请重新读取快照；不能按未填写或不限城市处理。
    </p>
    <template v-else>
      <p>
        地点条件（送审时）：{{
          rule.mode === 'UNKNOWN' ? '未填写' : rule.mode === 'ANY_CITY' ? '不限城市' : '限定城市'
        }}
      </p>
      <ul v-if="rule.mode === 'SELECTED_CITIES'">
        <li v-for="city in rule.cities" :key="city.id">
          {{ city.regionName }} · {{ city.cityName }}
        </li>
      </ul>
      <p>此声明仅供后续地点匹配，不限制当前申请或入队；不表示距离、场地或交通可达性已核对。</p>
    </template>
  </div>
</template>
