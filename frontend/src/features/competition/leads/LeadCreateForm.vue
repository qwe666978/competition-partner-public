<script setup lang="ts">
import { ref } from 'vue'
import { ElButton } from 'element-plus'
defineProps<{ busy: boolean }>()
const emit = defineEmits<{ submit: [body: { sourceUrl: string; note: string }] }>()
const sourceUrl = ref(''),
  note = ref('')
</script>
<template>
  <form class="form-card lead-form" @submit.prevent="emit('submit', { sourceUrl, note })">
    <h2>提交赛事线索</h2>
    <p>
      线索仅本人及领取的审核员可见，不会直接发布。请勿填写私人凭据、联系方式或带私人令牌的地址。
    </p>
    <label for="lead-source">来源网址</label>
    <input
      id="lead-source"
      v-model="sourceUrl"
      type="url"
      required
      maxlength="2048"
      :disabled="busy"
      placeholder="https://example.com/notice"
    />
    <label for="lead-note">线索说明</label>
    <textarea
      id="lead-note"
      v-model="note"
      required
      maxlength="1000"
      rows="4"
      :disabled="busy"
      placeholder="赛事名称、届次、发现的信息或需要纠正的内容"
    />
    <ElButton type="primary" native-type="submit" :loading="busy">提交线索</ElButton>
  </form>
</template>
