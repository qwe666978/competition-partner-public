<script setup lang="ts">
import { onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { RouterLink, onBeforeRouteLeave } from 'vue-router'
import { ElButton } from 'element-plus'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { levelSettingsApi as api, modes, type Preference } from './api'
import LevelEditor from './LevelEditor.vue'
import '../personal-sport/personal-sport.css'
import '../sport-positions/sport-positions.css'
import './sport-levels.css'
const n = ref(1),
  selected = ref(''),
  dirty = ref(false),
  busy = ref(false)
const list = reactive(usePageRead(() => api.list(n.value), { private: true, key: () => n.value }))
function leave() {
  return (
    !busy.value &&
    (!dirty.value || globalThis.window.confirm('有未保存或尚未核对的水平选择。确认放弃并离开？'))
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
    items: list.data.items.map((s) => (s.sport.id === p.sport.id ? p : s)),
  }
}
function accessLost(status: number) {
  selected.value = ''
  dirty.value = busy.value = false
  list.data = null
  list.status = status
  list.error = '访问权限已变化，请重新登录或核对账号。'
  if (status === 401 && list.session.user)
    list.session.clearIfCurrent(list.session.user.id, list.session.authGeneration)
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
  <div
    class="page-container account-page sport-settings-page position-settings-page level-settings-page"
  >
    <div class="page-title-row">
      <div>
        <h1>私人运动水平</h1>
        <p>按运动项目记录绑定量表版本的自评等级，仅本人可见。</p>
      </div>
    </div>
    <section class="form-card sport-settings-section" aria-labelledby="position-list-title">
      <div class="sport-section-heading">
        <h2 id="position-list-title">选择要编辑的运动项目</h2>
        <ElButton :disabled="list.loading || busy" @click="read()">重新读取项目清单</ElButton>
      </div>
      <p>
        请在<RouterLink class="text-link" to="/account/personal-sport">运动意愿与授权</RouterLink
        >中选择项目。移除项目不会删除旧填写；未填写不代表最低等级。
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
            暂无可编辑项目。请先在“运动意愿与授权”选择运动项目；不会自动为你创建意愿。
          </p>
          <table v-else class="position-projects">
            <caption class="visually-hidden">
              本人的运动项目及水平填写状态
            </caption>
            <thead>
              <tr>
                <th scope="col">运动项目</th>
                <th scope="col">当前状态</th>
                <th scope="col">已保存水平</th>
                <th scope="col">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="p in list.data.items" :key="p.sport.id">
                <th scope="row">{{ p.sport.name }}</th>
                <td>
                  {{ p.sport.enabled ? '启用' : '已停用' }} ·
                  {{ p.sportSelected ? '当前已选' : '保留填写' }}
                </td>
                <td>{{ p.selection?.level.name ?? modes[p.mode] }}</td>
                <td>
                  <ElButton
                    :disabled="busy"
                    :aria-pressed="selected === p.sport.id"
                    @click="open(p.sport.id)"
                    >{{ selected === p.sport.id ? '正在编辑' : '填写水平' }}
                    {{ p.sport.name }}</ElButton
                  >
                </td>
              </tr>
            </tbody>
          </table>
          <div class="sport-pagination">
            <ElButton :disabled="list.loading || busy || n <= 1" @click="read(n - 1)"
              >上一页项目</ElButton
            ><span>项目第 {{ n }} 页 · 共 {{ list.data.total }} 项</span
            ><ElButton
              :disabled="list.loading || busy || n * 20 >= list.data.total"
              @click="read(n + 1)"
              >下一页项目</ElButton
            >
          </div>
        </template>
      </ReadState>
    </section>
    <LevelEditor
      v-if="selected && list.session.user"
      :key="selected"
      :sport-id="selected"
      @state="
        (d, b) => {
          dirty = d
          busy = b
        }
      "
      @saved="saved"
      @access-lost="accessLost"
    />
    <p class="sport-limit-note">
      自评水平默认私有。授权后，推荐会按同一量表核对岗位区间和目标等级。自评不能证明竞技水平或报名资格。
    </p>
  </div>
</template>
