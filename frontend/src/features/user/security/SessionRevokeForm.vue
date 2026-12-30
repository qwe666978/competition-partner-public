<script setup lang="ts">
import { ref } from 'vue'
import { ElButton, ElInput } from 'element-plus'
defineProps<{ disabled: boolean; busy: boolean }>()
const emit = defineEmits<{ submit: [currentPassword: string] }>()
const currentPassword = ref('')
const validation = ref('')
function submit() {
  validation.value = currentPassword.value ? '' : '请输入当前密码。'
  if (!validation.value) emit('submit', currentPassword.value)
}
</script>

<template>
  <section class="security-section" aria-labelledby="revoke-sessions-title">
    <h2 id="revoke-sessions-title">退出全部登录</h2>
    <p>
      验证当前密码后退出当前登录。其他页面或设备在下一次请求时也需要重新登录，已保存的资料会保留。
    </p>
    <form class="account-form" novalidate @submit.prevent="submit">
      <fieldset :disabled="disabled">
        <div class="field">
          <label for="revoke-current-password">验证当前密码</label>
          <ElInput
            id="revoke-current-password"
            v-model="currentPassword"
            type="password"
            autocomplete="current-password"
            :disabled="disabled"
          />
        </div>
        <p v-if="validation" role="alert" class="field-error">{{ validation }}</p>
        <ElButton native-type="submit" :disabled="disabled" :loading="busy">{{
          busy ? '正在退出…' : '退出所有登录'
        }}</ElButton>
      </fieldset>
    </form>
  </section>
</template>
