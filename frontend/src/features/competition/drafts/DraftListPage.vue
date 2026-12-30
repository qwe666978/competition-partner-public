<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { ElButton, ElSkeleton } from 'element-plus'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { useSessionStore } from '../../../stores/session'
import { draftApi } from './api'
import type { DraftPage } from './types'
import { reviewLabel, publicationLabel } from '../moderation/actionKeys'

const session = useSessionStore()
const result = ref<DraftPage | null>(null)
const page = ref(1)
const loading = ref(false)
const feedback = ref('')
const needsLogin = ref(false)
let generation = 0
onBeforeUnmount(() => generation++)
async function load() {
  if (!session.user) return
  const userId = session.user.id,
    authGeneration = session.authGeneration,
    token = ++generation
  const current = () =>
    token === generation && session.user?.id === userId && session.authGeneration === authGeneration
  loading.value = true
  feedback.value = ''
  needsLogin.value = false
  try {
    const data = await draftApi.list(page.value)
    if (current()) result.value = data
  } catch (error) {
    if (current()) {
      feedback.value = errorMessage(error)
      needsLogin.value = error instanceof ApiError && error.status === 401
    }
  } finally {
    if (current()) loading.value = false
  }
}
watch(
  [() => session.user?.id, () => session.authGeneration],
  () => {
    generation++
    result.value = null
    page.value = 1
    loading.value = false
    feedback.value = ''
    needsLogin.value = false
    if (session.user) void load()
  },
  { immediate: true },
)
async function move(delta: number) {
  page.value += delta
  await load()
}
async function retry() {
  if (session.user) await load()
  else await session.restoreSession()
}
const time = (value: string) => new Date(value).toLocaleString('zh-CN', { hour12: false })
</script>

<template>
  <div class="page-container account-page draft-page">
    <div class="page-title-row">
      <div>
        <span class="eyebrow">整理可信的赛事来源</span>
        <h1>我的赛事草稿</h1>
        <p>管理自己的投稿、审核结果和新修订。只有通过审核的版本才向所有人展示。</p>
      </div>
      <RouterLink
        v-if="session.user && !needsLogin"
        to="/account/competition-drafts/new"
        class="button-link primary small"
        >新建赛事草稿</RouterLink
      >
    </div>
    <ElSkeleton
      v-if="!session.initialized || session.loading || loading"
      :rows="6"
      animated
      class="form-card"
      aria-label="正在读取赛事草稿"
    />
    <section v-else-if="session.error" class="empty-state form-card">
      <h2>暂时无法确认登录状态</h2>
      <FeedbackAlert :message="session.error" /><ElButton @click="retry">重新加载</ElButton>
    </section>
    <section v-else-if="!session.user || needsLogin" class="empty-state form-card">
      <h2>登录后管理赛事草稿</h2>
      <p>草稿只向本人开放。</p>
      <RouterLink to="/login" class="button-link primary">去登录</RouterLink>
    </section>
    <section v-else-if="feedback" class="empty-state form-card">
      <h2>暂时无法读取赛事草稿</h2>
      <FeedbackAlert :message="feedback" /><ElButton @click="retry">重新加载</ElButton>
    </section>
    <section v-else-if="!result || !result.items.length" class="empty-state form-card">
      <h2>还没有赛事草稿</h2>
      <p>从官方来源整理赛事信息，保存后可继续编辑。</p>
    </section>
    <section v-else class="form-card draft-list-card">
      <table class="draft-table">
        <caption>
          本人投稿，共{{
            result.total
          }}条
        </caption>
        <thead>
          <tr>
            <th scope="col">赛事</th>
            <th scope="col">届次与赛道</th>
            <th scope="col">状态</th>
            <th scope="col">最近更新</th>
            <th scope="col">操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="draft in result.items" :key="draft.id">
            <td>
              <strong>{{ draft.title }}</strong
              ><small>{{ draft.seriesName }}</small>
            </td>
            <td>
              {{ draft.editionName }}<small>{{ draft.scopeName ?? '无独立赛道' }}</small>
            </td>
            <td>
              当前修订：{{ reviewLabel(draft.reviewStatus)
              }}<small
                >赛事整体：{{ publicationLabel(draft.publicationStatus)
                }}{{
                  draft.reviewStatus === 'DRAFT' && draft.publicationStatus === 'PUBLISHED'
                    ? '（旧已审版）'
                    : ''
                }}</small
              >
            </td>
            <td>{{ time(draft.updatedAt) }}</td>
            <td>
              <RouterLink :to="`/account/competition-drafts/${draft.id}`" class="text-link"
                >查看与编辑</RouterLink
              >
            </td>
          </tr>
        </tbody>
      </table>
      <div v-if="result.page > 1 || result.total > result.size" class="draft-pagination">
        <ElButton :disabled="page <= 1" @click="move(-1)">上一页</ElButton
        ><span>第{{ result.page }}页 · 共{{ result.total }}条</span
        ><ElButton :disabled="result.page * result.size >= result.total" @click="move(1)"
          >下一页</ElButton
        >
      </div>
    </section>
  </div>
</template>
