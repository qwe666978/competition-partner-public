<script setup lang="ts">
import { computed } from 'vue'
import { isPlatformSnapshot } from './model'
const props = defineProps<{ requirement: unknown; game: unknown }>()
const rule = computed(() =>
  isPlatformSnapshot(props.requirement, props.game) ? props.requirement : null,
)
</script>
<template>
  <section aria-label="送审游戏平台要求">
    <h3>游戏平台要求（送审时）</h3>
    <p v-if="!rule" role="alert">
      平台要求快照未能完整读取，不能按未填写或平台兼容处理。请核对服务版本并重新读取完整快照。
    </p>
    <template v-else
      ><p v-if="rule.mode === 'UNKNOWN'">未填写；不从游戏名称或成员资料推断平台兼容。</p>
      <p v-else>{{ rule.platform?.name }} · 提交时启用</p>
      <p>
        这是冻结的平台声明。提交时启用不代表当前仍启用，不证明成员设备、账号资格、跨平台互通或官方报名；审核前仍须核对当前条件。
      </p></template
    >
  </section>
</template>
