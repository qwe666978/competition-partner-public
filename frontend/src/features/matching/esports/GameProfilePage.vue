<script setup lang="ts">
import { ref } from 'vue'
import { RouterLink, useRoute, onBeforeRouteLeave, onBeforeRouteUpdate } from 'vue-router'
import EsportsPermissions from './EsportsPermissions.vue'
import GameProfileForm from './GameProfileForm.vue'
import '../../../styles/workspace.css'
const route = useRoute()
const form = ref<{ dirty: boolean }>()
const leave = () => !form.value?.dirty || globalThis.confirm('有尚未保存的修改，确定离开吗？')
onBeforeRouteLeave(leave)
onBeforeRouteUpdate(leave)
</script>
<template>
  <main class="page-container workspace">
    <div class="heading">
      <h1>电竞资料与推荐</h1>
      <RouterLink class="action" to="/account/recommendations?categoryCode=ESPORTS"
        >查看电竞岗位</RouterLink
      >
    </div>
    <nav class="tabs" aria-label="电竞资料">
      <RouterLink
        to="/account/game-profile"
        :aria-current="route.query.tab === 'access' ? undefined : 'page'"
        >我的区服与段位</RouterLink
      >
      <RouterLink
        to="/account/game-profile?tab=access"
        :aria-current="route.query.tab === 'access' ? 'page' : undefined"
        >推荐授权</RouterLink
      >
    </nav>
    <EsportsPermissions ref="form" v-if="route.query.tab === 'access'" />
    <GameProfileForm ref="form" v-else />
  </main>
</template>
