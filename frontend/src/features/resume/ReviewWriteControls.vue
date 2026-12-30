<script setup lang="ts">
import { ElButton } from 'element-plus'
import FeedbackAlert from '../../components/FeedbackAlert.vue'
import type { useReviewWrite } from './useReviewWrite'
defineProps<{
  command: ReturnType<typeof useReviewWrite>
  label: string
  confirmation: string
  disabled?: boolean
}>()
const emit = defineEmits<{ perform: []; confirm: [value: boolean] }>()
function confirm(event: Event) {
  emit('confirm', (event.target as HTMLInputElement).checked)
}
</script>
<template>
  <FeedbackAlert
    :message="command.state.message"
    :type="command.state.done ? 'success' : 'error'"
  /><template v-if="!command.state.done"
    ><label class="resume-confirm"
      ><input
        :checked="command.state.confirmed"
        @change="confirm"
        type="checkbox"
        :disabled="
          disabled || command.state.busy || command.state.blocked || command.state.uncertain
        "
      />{{ confirmation }}</label
    ><ElButton
      type="primary"
      :disabled="
        disabled || !command.state.confirmed || command.state.blocked || command.state.uncertain
      "
      :loading="command.state.busy"
      @click="$emit('perform')"
      >{{ label }}</ElButton
    ><ElButton v-if="command.state.uncertain" :disabled="command.state.busy" @click="command.run()"
      >重试原请求</ElButton
    ></template
  >
</template>
