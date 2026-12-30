<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { useSessionStore } from '../../../stores/session'
import { formatTime } from '../moderation/actionKeys'
import { clipboard, copyAddress } from './copy'
import type { PublicLink } from './types'

const props = defineProps<{
  scopeId: string
  revisionId: string
  revisionNo: number
  links: PublicLink[]
  entryMode: string
  sourceVerifiedAt?: string | null
}>()
const route = useRoute(),
  session = useSessionStore()
const busy = ref(''),
  message = ref('')
let generation = 0
const context = () =>
  JSON.stringify([
    route.fullPath,
    props.scopeId,
    props.revisionId,
    props.revisionNo,
    props.links,
    session.user?.id,
    session.authGeneration,
  ])
const addresses = computed(() =>
  props.links.map((link) => {
    try {
      return { link, address: copyAddress(link) }
    } catch {
      return { link, address: null }
    }
  }),
)
const label = (link: PublicLink) => (link.type === 'ANNOUNCEMENT' ? '官方公告地址' : '官方报名地址')
function reset() {
  generation++
  busy.value = ''
  message.value = ''
}
watch(context, reset)
onMounted(() => globalThis.addEventListener('pagehide', reset))
onBeforeUnmount(() => {
  globalThis.removeEventListener('pagehide', reset)
  reset()
})
async function copy(link: PublicLink) {
  if (busy.value) return
  const token = ++generation,
    identity = context()
  busy.value = link.id
  message.value = ''
  const current = () => token === generation && identity === context()
  try {
    await clipboard.write(copyAddress(link))
    if (current()) message.value = '地址已复制，请自行粘贴到浏览器打开。'
  } catch {
    if (current()) message.value = '无法自动复制，请在地址框中选择文字，手动复制。'
  } finally {
    if (current()) busy.value = ''
  }
}
function select(event: Event) {
  ;(event.target as unknown as { select(): void }).select()
}
</script>
<template>
  <section class="official-links" aria-label="官方来源与入口">
    <h2>官方来源与入口</h2>
    <p>以下为当前已审版本记录的地址，请自行复制到浏览器打开。平台审核不是主办方认证。</p>
    <p>
      第{{ revisionNo }}版 · 最近核验时间：{{
        sourceVerifiedAt ? formatTime(sourceVerifiedAt) : '未记录'
      }}
    </p>
    <p v-if="!links.length">当前没有可用的已审外链。</p>
    <div v-for="{ link, address } in addresses" :key="link.id" class="official-copy-card">
      <label :for="`official-address-${scopeId}-${link.id}`">{{ label(link) }}</label>
      <p class="official-domain">
        {{ link.unicodeHost
        }}<span v-if="link.unicodeHost !== link.asciiHost"> · {{ link.asciiHost }}</span>
      </p>
      <template v-if="address">
        <textarea
          :id="`official-address-${scopeId}-${link.id}`"
          :aria-label="label(link)"
          :value="address"
          readonly
          :spellcheck="false"
          rows="2"
          @focus="select"
        />
        <ElButton :disabled="!!busy" :loading="busy === link.id" @click="copy(link)"
          >复制{{ label(link) }}</ElButton
        >
        <p v-if="/^http:/i.test(address)">此地址使用未加密的HTTP连接，请谨慎提交个人信息。</p>
      </template>
      <p v-else role="alert">当前地址不可显示，请刷新赛事后重试。</p>
    </div>
    <p role="status" aria-live="polite">{{ message }}</p>
    <p v-if="entryMode === 'INDIVIDUAL'">这是个人赛，无需在本站建队即可自行访问官方页面。</p>
    <p v-else>站内组队不等于官方报名。</p>
    <p>
      显示或复制地址不表示已核实当前可达，也不保证官方系统开放或具备参赛资格。平台不代报名，复制不计为报名成功。
    </p>
  </section>
</template>
<style scoped>
.official-copy-card {
  margin: 20px 0;
}
.official-copy-card label {
  font-weight: 600;
}
.official-copy-card textarea {
  display: block;
  box-sizing: border-box;
  width: 100%;
  max-width: 900px;
  padding: 12px;
  margin: 8px 0;
  resize: vertical;
  font: inherit;
  overflow-wrap: anywhere;
  border: 1px solid #cbd3e2;
  border-radius: 6px;
}
.official-domain {
  overflow-wrap: anywhere;
}
</style>
