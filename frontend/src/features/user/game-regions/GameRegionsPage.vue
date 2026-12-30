<script setup lang="ts">
import { onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { RouterLink, onBeforeRouteLeave } from 'vue-router'
import { ElButton } from 'element-plus'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { regionSettingsApi as api, modes, type Preference } from './api'
import RegionEditor from './RegionEditor.vue'
import '../personal-sport/personal-sport.css'
import './game-regions.css'
const n = ref(1),
  selected = ref(''),
  dirty = ref(false),
  busy = ref(false)
const list = reactive(usePageRead(() => api.list(n.value), { private: true, key: () => n.value }))
function leave() {
  return (
    !busy.value &&
    (!dirty.value || globalThis.window.confirm('有未保存或尚未核对的区服选择。确认放弃并离开？'))
  )
}
function open(id: string) {
  if (id !== selected.value && leave()) {
    selected.value = id
    dirty.value = busy.value = false
  }
}
function read(page = n.value) {
  if (!leave()) return
  selected.value = ''
  dirty.value = busy.value = false
  if (page === n.value) void list.reload()
  else n.value = page
}
function saved(p: Preference) {
  if (!list.data) return
  list.data = {
    ...list.data,
    items: list.data.items.map((s) => (s.platform.id === p.platform.id ? p : s)),
  }
}
watch(
  [() => list.session.user?.id, () => list.session.authGeneration],
  () => {
    selected.value = ''
    dirty.value = busy.value = false
    n.value = 1
  },
  { flush: 'sync' },
)
watch(
  () => list.status,
  (s) => {
    if ([401, 403, 404].includes(s)) {
      selected.value = ''
      list.data = null
    }
  },
)
onBeforeRouteLeave(leave)
function unload(e: globalThis.BeforeUnloadEvent) {
  if (dirty.value || busy.value) {
    e.preventDefault()
    e.returnValue = ''
  }
}
onMounted(() => globalThis.window.addEventListener('beforeunload', unload))
onBeforeUnmount(() => globalThis.window.removeEventListener('beforeunload', unload))
</script>
<template>
  <div class="page-container account-page sport-settings-page region-settings-page">
    <div class="page-title-row">
      <div>
        <h1>私人游戏区服</h1>
        <p>按平台记录你愿意使用的区服，仅本人可见。</p>
      </div>
    </div>
    <section class="form-card sport-settings-section" aria-labelledby="region-list-title">
      <div class="sport-section-heading">
        <h2 id="region-list-title">选择要编辑的平台</h2>
        <ElButton :disabled="list.loading || busy" @click="read()">重新读取平台清单</ElButton>
      </div>
      <p>
        可在<RouterLink class="text-link" to="/account/game-platforms">私人游戏平台</RouterLink
        >中选择平台，在<RouterLink class="text-link" to="/account/game-region-matching"
          >区服意愿匹配授权</RouterLink
        >中决定是否用于匹配。移除平台不会删除旧填写；未填写不等于不愿使用区服。
      </p>
      <ReadState
        :loading="list.loading || list.session.loading"
        :error="list.error || list.session.error"
        :status="list.status"
        :login="!list.session.user && !list.session.error"
        @retry="list.session.user ? read() : list.retry()"
      >
        <template v-if="list.data"
          ><p v-if="!list.data.items.length">
            暂无可编辑平台。请先在“私人游戏平台”选择平台；不会自动为你创建意愿。
          </p>
          <table v-else class="region-projects">
            <caption class="visually-hidden">
              本人的平台及区服填写状态
            </caption>
            <thead>
              <tr>
                <th scope="col">平台</th>
                <th scope="col">当前状态</th>
                <th scope="col">已保存意愿</th>
                <th scope="col">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="p in list.data.items" :key="p.platform.id">
                <th scope="row">{{ p.platform.name }}</th>
                <td>
                  {{ p.platform.enabled ? '启用' : '已停用' }} ·
                  {{ p.platformSelected ? '当前已选' : '保留填写' }}
                </td>
                <td>{{ modes[p.mode] }}</td>
                <td>
                  <ElButton
                    :disabled="busy"
                    :aria-pressed="selected === p.platform.id"
                    @click="open(p.platform.id)"
                    >{{ selected === p.platform.id ? '正在编辑' : '编辑区服' }}
                    {{ p.platform.name }}</ElButton
                  >
                </td>
              </tr>
            </tbody>
          </table>
          <div class="sport-pagination">
            <ElButton :disabled="list.loading || busy || n <= 1" @click="read(n - 1)"
              >上一页平台</ElButton
            ><span>平台第 {{ n }} 页 · 共 {{ list.data.total }} 项</span
            ><ElButton
              :disabled="list.loading || busy || n * 20 >= list.data.total"
              @click="read(n + 1)"
              >下一页平台</ElButton
            >
          </div>
        </template>
      </ReadState>
    </section>
    <RegionEditor
      v-if="selected && list.session.user"
      :key="selected"
      :platform-id="selected"
      @state="
        (d, b) => {
          dirty = d
          busy = b
        }
      "
      @saved="saved"
    />
    <p class="sport-limit-note">
      私人区服不会公开，也不会自动用于匹配。本页只保存本人意愿，不授予任何用途授权，申请和入队规则不变。
    </p>
  </div>
</template>
