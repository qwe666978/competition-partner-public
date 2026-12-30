<script setup lang="ts">
import { onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import { ElButton } from 'element-plus'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { platformSettingsApi as api, modes, type Preference } from './api'
import PlatformEditor from './PlatformEditor.vue'
import '../personal-sport/personal-sport.css'
import './game-platforms.css'
const n = ref(1),
  selected = ref(''),
  dirty = ref(false),
  busy = ref(false)
const list = reactive(usePageRead(() => api.list(n.value), { private: true, key: () => n.value }))
function leave() {
  return (
    !busy.value &&
    (!dirty.value || globalThis.window.confirm('有未保存或尚未核对的平台选择。确认放弃并离开？'))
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
    items: list.data.items.map((s) => (s.game.id === p.game.id ? p : s)),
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
  <div class="page-container account-page sport-settings-page platform-settings-page">
    <div class="page-title-row">
      <div>
        <h1>私人游戏平台</h1>
        <p>按游戏记录你愿意使用的平台，仅本人可见。</p>
      </div>
    </div>
    <section class="form-card sport-settings-section" aria-labelledby="platform-list-title">
      <div class="sport-section-heading">
        <h2 id="platform-list-title">选择要编辑的游戏</h2>
        <ElButton :disabled="list.loading || busy" @click="read()">重新读取游戏清单</ElButton>
      </div>
      <p>
        清单包含当前所选游戏及保留私人填写的游戏。移除游戏不会删除旧填写；未填写不等于不愿使用平台。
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
            暂无可编辑游戏。请先在“私人电竞游戏意愿”选择游戏；不会自动为你创建意愿。
          </p>
          <table v-else class="platform-projects">
            <caption class="visually-hidden">
              本人的游戏及平台填写状态
            </caption>
            <thead>
              <tr>
                <th scope="col">游戏</th>
                <th scope="col">当前状态</th>
                <th scope="col">已保存意愿</th>
                <th scope="col">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="p in list.data.items" :key="p.game.id">
                <th scope="row">{{ p.game.name }}</th>
                <td>
                  {{ p.game.enabled ? '启用' : '已停用' }} ·
                  {{ p.gameSelected ? '当前已选' : '保留填写' }}
                </td>
                <td>{{ modes[p.mode] }}</td>
                <td>
                  <ElButton
                    :disabled="busy"
                    :aria-pressed="selected === p.game.id"
                    @click="open(p.game.id)"
                    >{{ selected === p.game.id ? '正在编辑' : '编辑平台' }}
                    {{ p.game.name }}</ElButton
                  >
                </td>
              </tr>
            </tbody>
          </table>
          <div class="sport-pagination">
            <ElButton :disabled="list.loading || busy || n <= 1" @click="read(n - 1)"
              >上一页游戏</ElButton
            ><span>游戏第 {{ n }} 页 · 共 {{ list.data.total }} 项</span
            ><ElButton
              :disabled="list.loading || busy || n * 20 >= list.data.total"
              @click="read(n + 1)"
              >下一页游戏</ElButton
            >
          </div>
        </template>
      </ReadState>
    </section>
    <PlatformEditor
      v-if="selected && list.session.user"
      :key="selected"
      :game-id="selected"
      @state="
        (d, b) => {
          dirty = d
          busy = b
        }
      "
      @saved="saved"
    />
    <p class="sport-limit-note">
      私人平台不会公开，也不会自动开启任何匹配授权。游戏意愿授权不包含平台资料；平台用途须独立授权，申请和入队规则不变。
    </p>
  </div>
</template>
