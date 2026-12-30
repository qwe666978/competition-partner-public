<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { afterLogin, loginQuery } from './login-return'
import { ElButton, ElCheckbox, ElInput } from 'element-plus'
import { ApiError, errorMessage } from '../../api/http'
import FeedbackAlert from '../../components/FeedbackAlert.vue'
import { useSessionStore } from '../../stores/session'
import { authApi } from './api'
import { emailError, passwordError, passwordHint, passwordMinimum } from './validation'

const route = useRoute()
const router = useRouter()
const session = useSessionStore()
const isRegister = computed(() => route.name === 'register')
const continuation = computed(() => loginQuery(route.query.next, route.query))
const form = reactive({ email: '', password: '', nickname: '', adultConfirmed: false })
const fieldErrors = ref<Record<string, string>>({})
const feedback = ref('')
const submitting = ref(false)
watch(isRegister, () => {
  feedback.value = ''
  fieldErrors.value = {}
  form.password = ''
})

async function submit() {
  if (submitting.value) return
  feedback.value = ''
  const errors: Record<string, string> = {}
  const email = form.email.trim()
  if (emailError(email)) errors.email = emailError(email)
  if (isRegister.value) {
    if (passwordError(form.password)) errors.password = passwordError(form.password)
    if (!form.nickname.trim() || form.nickname.trim().length > 40)
      errors.nickname = '昵称需要 1～40 个字符。'
    if (!form.adultConfirmed) errors.ageBand = '本地测试仅向已满 18 岁的测试者开放。'
  } else if (!form.password) errors.password = '请输入密码。'
  fieldErrors.value = errors
  if (Object.keys(errors).length) return
  submitting.value = true
  try {
    if (isRegister.value) {
      await authApi.register({
        email,
        password: form.password,
        nickname: form.nickname.trim(),
        ageBand: 'ADULT',
      })
      form.password = ''
      await router.push({ name: 'login', query: { ...continuation.value, registered: '1' } })
    } else {
      await session.login({ email, password: form.password })
      form.password = ''
      await router.replace(afterLogin(route.query))
    }
  } catch (error) {
    feedback.value =
      error instanceof ApiError && error.details.code === 'INVALID_CREDENTIALS'
        ? '用户名、邮箱或密码不正确，或账号暂不可用。'
        : errorMessage(error)
    if (error instanceof ApiError) fieldErrors.value = error.details.fieldErrors ?? {}
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="page-container auth-layout">
    <aside class="auth-intro">
      <span class="eyebrow">属于每一位竞赛爱好者</span>
      <h1>好的合作，<br />从认识彼此开始。</h1>
      <p>无需以学校或专业定义自己。把你的兴趣和背景带来，让未来的队友更了解你。</p>
      <div class="intro-principles">
        <div>
          <span>01</span>
          <p><strong>由你决定</strong>申请和邀请，都需要用户自主确认。</p>
        </div>
        <div>
          <span>02</span>
          <p><strong>尊重隐私</strong>履历与证明材料分别授权，默认私有。</p>
        </div>
        <div>
          <span>03</span>
          <p><strong>如实记录</strong>站内合作与官方参赛、获奖分别说明。</p>
        </div>
      </div>
      <p class="intro-caption">本地测试可体验组队与履历，请登录后按页面提示操作。</p>
    </aside>
    <section
      class="form-card auth-card"
      :aria-labelledby="isRegister ? 'register-title' : 'login-title'"
    >
      <div class="form-card-heading">
        <span class="form-emblem" aria-hidden="true">↗</span>
        <h2 :id="isRegister ? 'register-title' : 'login-title'">
          {{ isRegister ? '创建账号' : '欢迎回来' }}
        </h2>
        <p>
          {{ isRegister ? '迈出认识未来队友的第一步。' : '登录后，继续完善你的个人资料。' }}
        </p>
      </div>
      <FeedbackAlert
        v-if="!isRegister && route.query.registered === '1'"
        message="账号已创建。请使用刚才的邮箱和密码登录。"
        type="success"
      />
      <FeedbackAlert :message="feedback" />
      <FeedbackAlert
        v-if="!isRegister && route.query.passwordChanged === '1'"
        message="密码已修改，所有旧登录已失效。请使用新密码重新登录。"
        type="success"
      />
      <FeedbackAlert
        v-if="!isRegister && route.query.sessionsRevoked === '1'"
        message="已退出全部登录。请重新登录后继续。"
        type="success"
      />
      <FeedbackAlert
        v-if="!isRegister && route.query.sessionExpired === '1'"
        message="登录已失效，请重新登录。"
        type="warning"
      />
      <form class="account-form" novalidate @submit.prevent="submit">
        <div v-if="isRegister" class="field">
          <label for="nickname">昵称 <span class="required">*</span></label
          ><ElInput
            id="nickname"
            v-model="form.nickname"
            name="nickname"
            autocomplete="nickname"
            maxlength="40"
            placeholder="你希望大家如何称呼你"
            :aria-invalid="!!fieldErrors.nickname"
            :aria-describedby="fieldErrors.nickname ? 'nickname-error' : undefined"
          /><span v-if="fieldErrors.nickname" id="nickname-error" class="field-error">{{
            fieldErrors.nickname
          }}</span>
        </div>
        <div class="field">
          <label for="email">邮箱 <span class="required">*</span></label
          ><ElInput
            id="email"
            v-model="form.email"
            name="email"
            type="email"
            :autocomplete="isRegister ? 'email' : 'username'"
            maxlength="254"
            placeholder="you@example.com"
            :aria-invalid="!!fieldErrors.email"
            :aria-describedby="fieldErrors.email ? 'email-error' : undefined"
          /><span v-if="fieldErrors.email" id="email-error" class="field-error">{{
            fieldErrors.email
          }}</span>
        </div>
        <div class="field">
          <label for="password">密码 <span class="required">*</span></label
          ><ElInput
            id="password"
            v-model="form.password"
            name="password"
            type="password"
            :autocomplete="isRegister ? 'new-password' : 'current-password'"
            show-password
            :placeholder="isRegister ? passwordMinimum : '请输入密码'"
            :aria-invalid="!!fieldErrors.password"
            aria-describedby="password-help password-error"
          /><small v-if="isRegister" id="password-help" class="field-help"
            >{{ passwordHint }}请使用独立的测试密码。</small
          ><span v-if="fieldErrors.password" id="password-error" class="field-error">{{
            fieldErrors.password
          }}</span>
        </div>
        <div v-if="isRegister" class="age-confirmation">
          <ElCheckbox v-model="form.adultConfirmed"
            >我已满 18 岁，了解当前仅为本地测试版本</ElCheckbox
          ><span v-if="fieldErrors.ageBand" class="field-error">{{ fieldErrors.ageBand }}</span>
        </div>
        <ElButton type="primary" native-type="submit" class="wide-button" :loading="submitting">{{
          submitting ? '正在提交…' : isRegister ? '创建账号' : '登录'
        }}</ElButton>
      </form>
      <p v-if="!isRegister" class="auth-switch">
        <RouterLink to="/forgot-password">忘记密码？</RouterLink>
      </p>
      <p class="auth-switch">
        {{ isRegister ? '已有账号？' : '还没有账号？'
        }}<RouterLink :to="{ path: isRegister ? '/login' : '/register', query: continuation }">{{
          isRegister ? '去登录' : '创建账号'
        }}</RouterLink>
      </p>
      <div class="form-notice">
        {{
          isRegister
            ? '目前仅支持成年用户本机使用。年龄声明不能替代身份核验。'
            : '登录后可在账号安全里生成恢复码，请单独妥善保存。'
        }}
      </div>
    </section>
  </div>
</template>
