<script setup lang="ts">
import { RouterLink } from 'vue-router'
</script>
<template>
  <section class="empty-state page-container">
    <span class="eyebrow">404</span>
    <h1>这个页面暂时找不到</h1>
    <p>链接可能有误，也可能对应的功能尚未开放。</p>
    <RouterLink to="/" class="button-link primary">返回首页</RouterLink>
  </section>
</template>
