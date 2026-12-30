<script setup lang="ts">
import { computed, inject } from 'vue'
import { RouterLink, routeLocationKey } from 'vue-router'
import { loginQuery } from '../../auth/login-return'
import { ElButton, ElSkeleton } from 'element-plus'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
defineProps<{
  loading: boolean
  error: string
  status: number
  login?: boolean
  forbidden?: boolean
}>()
defineEmits<{ retry: [] }>()
const route = inject(routeLocationKey, undefined)
const loginLink = computed(() => ({ path: '/login', query: loginQuery(route?.path, route?.query) }))
</script>
<template>
  <ElSkeleton v-if="loading" :rows="6" animated class="form-card" aria-label="正在读取资料" />
  <section v-else-if="login" class="empty-state form-card">
    <h2>登录后继续</h2>
    <p>此页面只向获授权的账号开放。</p>
    <RouterLink :to="loginLink" class="button-link primary">去登录</RouterLink>
  </section>
  <section v-else-if="forbidden || status === 403" class="empty-state form-card">
    <h2>没有此页面的操作权限</h2>
    <p>服务器会核对当前账号权限及可访问的对象范围。</p>
  </section>
  <section v-else-if="error" class="empty-state form-card">
    <h2>
      {{
        status === 404 ? '未找到可访问的资料' : status === 401 ? '登录已失效' : '暂时无法读取资料'
      }}
    </h2>
    <FeedbackAlert :message="error" /><RouterLink
      v-if="status === 401"
      :to="loginLink"
      class="button-link primary"
      >重新登录</RouterLink
    ><ElButton v-else @click="$emit('retry')">重新加载</ElButton>
  </section>
  <slot v-else />
</template>
