<script setup lang="ts">
import { onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import { ElButton } from 'element-plus'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { venueSettingsApi as api, modes } from './api'
import VenueEditor from './VenueEditor.vue'
import CityPicker from './CityPicker.vue'
import '../personal-sport/personal-sport.css'
import './sport-venues.css'
const n = ref(1),
  selected = ref(''),
  dirty = ref(false),
  busy = ref(false)
const list = reactive(usePageRead(() => api.list(n.value), { private: true, key: () => n.value }))
function leave() {
  return (
    !busy.value &&
    (!dirty.value || globalThis.window.confirm('有未保存或尚未核对的场地选择。确认放弃并离开？'))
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
function saved() {
  void list.reload()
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
  <div class="page-container account-page sport-settings-page venue-settings-page">
    <div class="page-title-row">
      <div>
        <h1>私人可达场地</h1>
        <p>按城市记录本人自述的合作意愿与可达判断，仅自己可见，不代表住址、距离或实际交通保证。</p>
      </div>
    </div>
    <section class="form-card sport-settings-section" aria-labelledby="venue-list-title">
      <div class="sport-section-heading">
        <h2 id="venue-list-title">本人已保存的城市</h2>
        <ElButton :disabled="list.loading || busy" @click="read()">重新读取城市清单</ElButton>
      </div>
      <p>
        包括停用后保留的私人填写；清单为空不代表所有城市都暂无可达场地。新增填写请在下方查询启用城市。
      </p>
      <ReadState
        :loading="list.loading || list.session.loading"
        :error="list.error || list.session.error"
        :status="list.status"
        :login="!list.session.user && !list.session.error"
        @retry="list.session.user ? read() : list.retry()"
      >
        <template v-if="list.data"
          ><p v-if="!list.data.items.length">尚未保存城市场地意愿，不会自动为你创建记录。</p>
          <table v-else class="venue-projects">
            <caption class="visually-hidden">
              本人已保存城市和场地填写状态
            </caption>
            <thead>
              <tr>
                <th scope="col">城市</th>
                <th scope="col">词典状态</th>
                <th scope="col">已保存意愿</th>
                <th scope="col">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="p in list.data.items" :key="p.city.id">
                <th scope="row">{{ p.city.regionName }} · {{ p.city.cityName }}</th>
                <td>{{ p.city.enabled ? '启用' : '已停用' }}</td>
                <td>{{ modes[p.mode] }}</td>
                <td>
                  <ElButton
                    :disabled="busy"
                    :aria-pressed="selected === p.city.id"
                    @click="open(p.city.id)"
                    >{{ selected === p.city.id ? '正在编辑' : '编辑场地' }}
                    {{ p.city.cityName }}</ElButton
                  >
                </td>
              </tr>
            </tbody>
          </table>
          <div class="sport-pagination">
            <ElButton :disabled="list.loading || busy || n <= 1" @click="read(n - 1)"
              >上一页已存城市</ElButton
            ><span>已存城市第 {{ n }} 页 · 共 {{ list.data.total }} 项</span
            ><ElButton
              :disabled="list.loading || busy || n * 20 >= list.data.total"
              @click="read(n + 1)"
              >下一页已存城市</ElButton
            >
          </div></template
        >
      </ReadState>
    </section>
    <CityPicker
      v-if="list.data && !list.error && list.session.user"
      :disabled="busy"
      @select="(c) => open(c.id)"
    />
    <VenueEditor
      v-if="selected && list.session.user"
      :key="selected"
      :city-id="selected"
      @state="
        (d, b) => {
          dirty = d
          busy = b
        }
      "
      @saved="saved"
    />
    <p class="sport-limit-note">
      填写和清空均不会公开资料、开启匹配用途或改变入队；没有场地评分。其他领域城市偏好保持独立，词典和自述也不证明设施适用或实际可达。
    </p>
  </div>
</template>
