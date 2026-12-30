<script setup lang="ts">
import { inject, onBeforeUnmount, onMounted, ref } from 'vue'
import { routerKey, START_LOCATION } from 'vue-router'
import { navigationState } from './navigationState'

const props = withDefaults(
  defineProps<{ title: string; name?: string; initialOpen?: boolean; top?: boolean }>(),
  {
    initialOpen: false,
    top: false,
  },
)
const panel = ref<HTMLDetailsElement>()
const router = inject(routerKey, undefined)
const remembered = inject(navigationState, undefined)?.()
const group = !props.top && props.name ? props.name + '/' + props.title : ''
const initiallyOpen = group ? (remembered?.get(group) ?? props.initialOpen) : props.initialOpen
function close() {
  if (panel.value) panel.value.open = false
}
function outside(event: PointerEvent) {
  if (event.target instanceof Node && !panel.value?.contains(event.target)) close()
}
function escape(event: KeyboardEvent) {
  if (event.key === 'Escape' && panel.value?.open) {
    close()
    panel.value.querySelector('summary')?.focus()
  }
}
// 只有顶部浮层互斥，并在成功跳转后关闭。页内分组由用户自行展开或收起。
// 顶栏可能先于异步页面出现。首屏就绪不算用户切换页面，保留刚展开的菜单。
const initialPath = router?.options.history.location
const removeHook = props.top
  ? router?.afterEach((to, from, failure) => {
      if (failure || (from === START_LOCATION && to.fullPath === initialPath)) return
      close()
    })
  : undefined
onMounted(() => {
  if (props.top) document.addEventListener('pointerdown', outside)
})
onBeforeUnmount(() => {
  if (group && panel.value) remembered?.set(group, panel.value.open)
  if (props.top) document.removeEventListener('pointerdown', outside)
  removeHook?.()
})
</script>

<template>
  <details
    ref="panel"
    :name="top ? name : undefined"
    :open="initiallyOpen"
    class="navigation-group"
    :class="{ 'navigation-group--top': top }"
    @keydown="escape"
  >
    <summary>{{ title }}</summary>
    <div class="navigation-group__items"><slot /></div>
  </details>
</template>

<style>
.navigation-group {
  border-bottom: 1px solid var(--line, #e4e9f1);
}
.navigation-group > summary {
  padding: 13px 12px;
  cursor: pointer;
  color: var(--text, #24354d);
  font-weight: 600;
}
.navigation-group > summary:focus-visible {
  outline: 2px solid var(--brand, #3155df);
  outline-offset: -2px;
}
.navigation-group__items {
  padding: 2px 10px 12px;
}
.navigation-group__items a {
  display: block;
  padding: 9px 10px;
  line-height: 1.55;
}
.navigation-group__items p {
  margin: 0;
}
.navigation-group--top {
  position: relative;
  display: flex;
  align-items: center;
  border: 0;
}
.navigation-group--top > summary {
  display: flex;
  align-items: center;
  gap: 9px;
  list-style: none;
  padding: 23px 5px;
  white-space: nowrap;
}
.navigation-group--top > summary::after {
  content: '';
  width: 6px;
  height: 6px;
  border-right: 1.5px solid;
  border-bottom: 1.5px solid;
  transform: translateY(-2px) rotate(45deg);
}
.navigation-group--top[open] > summary::after {
  transform: translateY(2px) rotate(225deg);
}
.navigation-group--top[open] > summary,
.navigation-group--top > summary:hover,
.navigation-group--top:has(.nav-current) > summary {
  color: var(--brand, #3155df);
}
.navigation-group--top .navigation-group__items {
  position: absolute;
  top: calc(100% - 3px);
  left: 0;
  width: 265px;
  max-height: 65vh;
  overflow-y: auto;
  z-index: 40;
  border: 1px solid var(--line, #e4e9f1);
  border-radius: 12px;
  background: var(--surface, #fff);
  box-shadow: 0 8px 25px #1a325d12;
  padding: 8px;
}
/* 窄桌面最右侧两组向左展开，保留完整的点击区域。 */
@media (max-width: 1060px) {
  .main-nav .navigation-group--top:nth-last-child(-n + 2) .navigation-group__items {
    right: 0;
    left: auto;
  }
}
.main-nav .navigation-group__items a {
  padding: 10px 12px;
  border: 0;
  min-height: 40px;
}
</style>
