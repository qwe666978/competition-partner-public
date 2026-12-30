<script setup lang="ts">
import PublicReviewSummary from '../review/PublicReviewSummary.vue'
import { computed, onMounted, onBeforeUnmount, ref, watch, nextTick } from 'vue'
import { useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { publicResumeApi } from './public-resume-api'
import { usePageRead } from '../competition/moderation/usePageRead'
import ReadState from '../competition/moderation/ReadState.vue'
import PublicResumeContent from './PublicResumeContent.vue'
import './resume.css'
const route = useRoute(),
  id = computed(() => String(route.params.publicId ?? '')),
  page = ref(1)
const { data, loading, error, status, retry, capture, current } = usePageRead(
  () => publicResumeApi.page(id.value, page.value),
  { key: () => `${id.value}:${page.value}` },
)
watch(
  id,
  () => {
    page.value = 1
  },
  { flush: 'sync' },
)
const robots = globalThis.document.createElement('meta')
robots.name = 'robots'
robots.content = 'noindex, nofollow, noarchive'
onMounted(() => globalThis.document.head.appendChild(robots))
onBeforeUnmount(() => robots.remove())
async function refresh() {
  data.value = null
  await retry()
}
async function printPublicPage() {
  if (loading.value || !data.value?.items.length) return
  const snapshot = capture()
  await refresh()
  await nextTick()
  if (current(snapshot) && !error.value && !loading.value && data.value?.items.length)
    globalThis.print()
}
</script>
<template>
  <div class="page-container account-page resume-page public-sheet">
    <div class="page-title-row">
      <div>
        <h1>公开竞赛履历</h1>
        <p>由本人选择公开的自述内容，不代表主办方认证。</p>
      </div>
      <div class="screen-only">
        <ElButton :disabled="loading" @click="refresh">重新读取公开内容</ElButton>
        <ElButton type="primary" :disabled="loading || !data?.items.length" @click="printPublicPage"
          >打印本页 / 存为 PDF</ElButton
        >
      </div>
    </div>
    <ReadState :loading="loading" :error="error" :status="status" @retry="refresh">
      <section v-if="data" class="form-card resume-content">
        <h2 class="resume-title">{{ data.publicName }}</h2>
        <p class="screen-only">
          这是本次读取的公开内容。发布者可关闭或修改授权，已读取的页面不会自动更新。
        </p>
        <p v-if="data.items.length" class="screen-only">
          打印前会重新核对公开内容。在打印窗口选择“另存为 PDF”即可保存当前第
          {{ page }} 页的公开经历。已保存的文件无法收回。
        </p>
        <PublicReviewSummary v-if="data.reviewSummary" :summary="data.reviewSummary" />
        <p v-if="!data.items.length" class="empty-state">
          当前没有可展示的公开经历，不表示此人没有参赛经验。
        </p>
        <article v-for="(item, index) in data.items" :key="index" class="publication-preview">
          <PublicResumeContent :content="item" />
        </article>
        <div class="resume-pagination screen-only">
          <ElButton :disabled="page <= 1 || loading" @click="page--">上一页</ElButton
          ><span>第 {{ page }} 页</span
          ><ElButton :disabled="loading || page * data.size >= data.total" @click="page++"
            >下一页</ElButton
          >
        </div>
        <a
          class="screen-only text-link"
          :href="'/account/reports?kind=PUBLIC_RESUME&reference=' + encodeURIComponent(id)"
          >举报此履历</a
        >
      </section>
    </ReadState>
  </div>
</template>

<style>
@media print {
  /* Restrict print to the public projection, excluding even teleported chat and dialogs. */
  body:has(.public-sheet) > :not(#app),
  #app:has(.public-sheet) > :not(#main-content),
  #main-content:has(.public-sheet) > :not(.public-sheet),
  .public-sheet .screen-only {
    display: none !important;
  }
  body:has(.public-sheet),
  body:has(.public-sheet) #app,
  body:has(.public-sheet) #main-content,
  .public-sheet.page-container,
  .public-sheet .form-card {
    display: block;
    min-width: 0;
    min-height: 0;
    max-width: none;
    width: auto;
    background: white;
    margin: 0;
    padding: 0;
    border: 0;
    box-shadow: none;
    overflow: visible;
    color: #141d31;
  }
  .public-sheet .publication-preview {
    break-inside: avoid;
    margin: 14pt 0;
    padding-top: 12pt;
  }
  .public-sheet h2,
  .public-sheet h3 {
    break-after: avoid;
  }
}
</style>
