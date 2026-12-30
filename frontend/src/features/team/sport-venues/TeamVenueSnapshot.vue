<script setup lang="ts">
import { computed } from 'vue'
import { isVenueSnapshot } from './model'
const props = defineProps<{ requirement: unknown }>()
const rule = computed(() => (isVenueSnapshot(props.requirement) ? props.requirement : null))
</script>
<template>
  <section aria-label="送审团队场地">
    <h3>团队场地（送审时）</h3>
    <p v-if="!rule" role="alert">
      团队场地快照未能完整读取，不能按未填写处理，请重新读取完整快照。
    </p>
    <template v-else>
      <p v-if="rule.mode === 'UNKNOWN'">未填写；不从旧城市文字或个人可达资料推断。</p>
      <template v-else>
        <p>{{ rule.city?.regionName }} · {{ rule.city?.cityName }} · 接受下列任一场地</p>
        <ul>
          <li v-for="venue in rule.venues" :key="venue.id">{{ venue.name }} · {{ venue.code }}</li>
        </ul>
      </template>
      <p>
        这是团队送审时的固定声明；提交时启用不代表当前仍启用，审核前须检查当前自动条件。不代表成员可达、场地预订或参赛资格。
      </p>
    </template>
  </section>
</template>
