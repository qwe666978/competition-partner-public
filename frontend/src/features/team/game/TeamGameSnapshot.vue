<script setup lang="ts">
import { computed } from 'vue'
import { isGameSnapshot } from './model'
const props = defineProps<{ requirement: unknown }>()
const rule = computed(() => (isGameSnapshot(props.requirement) ? props.requirement : null))
</script>
<template>
  <section aria-label="送审游戏要求">
    <h3>游戏要求（送审时）</h3>
    <p v-if="!rule" role="alert">
      游戏要求快照未能完整读取，不能按未填写处理，请重新读取完整快照。
    </p>
    <template v-else
      ><p v-if="rule.mode === 'UNKNOWN'">未填写；不从赛事标题或成员资料推断。</p>
      <p v-else>{{ rule.game?.name }} · 提交时启用</p>
      <p>
        这是冻结的团队游戏声明，不代表成员意愿、官方资格或平台、区服等条件已满足。提交时启用不代表当前仍启用，审核前须检查当前自动条件。
      </p></template
    >
  </section>
</template>
