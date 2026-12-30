<script setup lang="ts">
import type { Award } from './award-model'
import { RouterLink } from 'vue-router'
defineProps<{ awards: Award[]; editBase?: string }>()
</script>
<template>
  <p v-if="!awards.length">该版本尚未填写奖项，不代表没有获奖经历。</p>
  <ol v-else class="resume-history">
    <li v-for="a in awards" :key="a.awardId">
      <article>
        <h2>{{ a.name }}</h2>
        <p>用户自述奖项 · 未核验</p>
        <RouterLink v-if="editBase" :to="`${editBase}/${a.awardId}/edit`" class="text-link"
          >修改此奖项</RouterLink
        >
        <RouterLink
          v-if="editBase"
          :to="`${editBase}/${a.awardId}/remove`"
          class="resume-back text-link"
          >从新版本移除</RouterLink
        >
        <dl class="resume-details">
          <dt>等级说明</dt>
          <dd class="resume-text">{{ a.levelText || '未填写' }}</dd>
          <dt>获奖日期（本人填写）</dt>
          <dd>{{ a.awardedOn ?? '未填写' }}</dd>
          <dt>首次填写时间</dt>
          <dd>{{ new Date(a.createdAt).toLocaleString('zh-CN', { hour12: false }) }}</dd>
        </dl>
      </article>
    </li>
  </ol>
</template>
