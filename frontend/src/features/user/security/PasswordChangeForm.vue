<script setup lang="ts">
import { reactive, ref } from 'vue'
import { ElButton, ElInput } from 'element-plus'
import { passwordError, passwordHint } from '../../auth/validation'
import type { PasswordChange } from './types'
defineProps<{ disabled: boolean; busy: boolean }>()
const emit = defineEmits<{ submit: [input: PasswordChange] }>()
const form = reactive({ currentPassword: '', newPassword: '', confirmPassword: '' })
const validation = ref('')
function submit() {
  validation.value = !form.currentPassword
    ? '请输入当前密码。'
    : passwordError(form.newPassword) ||
      (form.newPassword !== form.confirmPassword ? '两次输入的新密码不一致。' : '')
  if (!validation.value)
    emit('submit', { currentPassword: form.currentPassword, newPassword: form.newPassword })
}
</script>

<template>
  <section class="security-section" aria-labelledby="change-password-title">
    <h2 id="change-password-title">修改密码</h2>
    <p>需要验证当前密码。修改成功后，包括当前页面在内的所有登录都会失效，请用新密码重新登录。</p>
    <form class="account-form" novalidate @submit.prevent="submit">
      <fieldset :disabled="disabled">
        <div class="field">
          <label for="security-current-password">当前密码</label>
          <ElInput
            id="security-current-password"
            v-model="form.currentPassword"
            type="password"
            autocomplete="current-password"
            :disabled="disabled"
          />
        </div>
        <div class="field">
          <label for="security-new-password">新密码</label>
          <ElInput
            id="security-new-password"
            v-model="form.newPassword"
            type="password"
            autocomplete="new-password"
            :disabled="disabled"
            aria-describedby="security-password-help"
          />
          <small id="security-password-help" class="field-help"
            >{{ passwordHint }}请勿重复使用当前密码。</small
          >
        </div>
        <div class="field">
          <label for="security-confirm-password">确认新密码</label>
          <ElInput
            id="security-confirm-password"
            v-model="form.confirmPassword"
            type="password"
            autocomplete="new-password"
            :disabled="disabled"
          />
        </div>
        <p v-if="validation" role="alert" class="field-error">{{ validation }}</p>
        <ElButton type="primary" native-type="submit" :disabled="disabled" :loading="busy">{{
          busy ? '正在修改…' : '修改密码并退出登录'
        }}</ElButton>
      </fieldset>
    </form>
  </section>
</template>
