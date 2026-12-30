<script setup lang="ts">
import { computed, ref, shallowRef, watch } from 'vue'
import { RouterLink, onBeforeRouteLeave } from 'vue-router'
import { ElButton } from 'element-plus'
import { ApiError } from '../../../api/http'
import { useSessionStore } from '../../../stores/session'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { venueCityApi, type AdminCity } from './cities'
import AdminSportVenuesPanel from './AdminSportVenuesPanel.vue'
import '../sport-catalog/sport-catalog.css'
import './venues.css'
const session = useSessionStore(),
  admin = computed(() => session.user?.roles.includes('ADMIN') ?? false)
const page = ref(1),
  keyword = ref(''),
  search = ref(''),
  selected = shallowRef<AdminCity | null>(null)
const panel = ref<{ canLeave: () => boolean } | null>(null)
const { data, loading, error, status, reload, retry } = usePageRead(
  () => {
    if (!admin.value)
      throw new ApiError(403, { code: 'ACCESS_DENIED', message: '只有管理员可以维护体育场地。' })
    return venueCityApi.list(page.value, keyword.value)
  },
  { private: true, key: () => JSON.stringify([page.value, keyword.value, admin.value]) },
)
function read(next = 1, find = false) {
  if (loading.value || selected.value) return
  const before = JSON.stringify([page.value, keyword.value])
  if (find) {
    keyword.value = search.value.trim()
    page.value = 1
  } else page.value = next
  if (before === JSON.stringify([page.value, keyword.value])) void reload()
}
function choose(city: AdminCity) {
  if (admin.value && !loading.value && !error.value && data.value?.items.includes(city))
    selected.value = { ...city }
}
async function close() {
  selected.value = null
  await reload()
}
watch(
  [() => session.user?.id, () => session.authGeneration, admin],
  () => {
    selected.value = null
    search.value = keyword.value = ''
    page.value = 1
  },
  { flush: 'sync' },
)
onBeforeRouteLeave(() => panel.value?.canLeave() ?? true)
</script>
<template>
  <div class="page-container account-page sport-catalog-page sport-venue-page">
    <div class="breadcrumb">
      <RouterLink to="/account">个人中心</RouterLink><span>/</span><span>体育场地词典</span>
    </div>
    <h1>体育场地词典</h1>
    <p>
      先选择已读取的城市，再维护场地。名称须人工核对，不填写精确地址、GPS或联系方式；词典不证明设施适用、营业或本人可达。
    </p>
    <AdminSportVenuesPanel
      v-if="admin && selected"
      ref="panel"
      :key="selected.id"
      :city="selected"
      @close="close"
    />
    <ReadState
      v-else
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      :forbidden="!!session.user && !admin"
      @retry="retry"
    >
      <section
        v-if="admin && data"
        class="form-card catalog-list venue-cities"
        aria-label="选择场地所属城市"
      >
        <div class="catalog-heading">
          <h2>选择所属城市</h2>
          <ElButton :disabled="loading" @click="read(page)">重新读取城市</ElButton>
        </div>
        <form class="catalog-search" @submit.prevent="read(1, true)">
          <label for="venue-city-search">按地区或城市名称搜索</label
          ><input
            id="venue-city-search"
            v-model="search"
            maxlength="60"
            :disabled="loading"
          /><ElButton native-type="submit" :disabled="loading">搜索城市</ElButton>
        </form>
        <p v-if="!data.items.length" role="status">
          没有匹配的城市。请核对搜索词；正式城市词典须由管理员维护，不自动生成。
        </p>
        <table v-else>
          <caption class="sr-only">
            城市及场地维护入口
          </caption>
          <thead>
            <tr>
              <th scope="col">地区</th>
              <th scope="col">城市</th>
              <th scope="col">最近读取状态</th>
              <th scope="col">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="city in data.items" :key="city.id">
              <td>{{ city.regionName }}</td>
              <td>{{ city.cityName }}</td>
              <td>{{ city.enabled ? '已启用' : '已停用' }}</td>
              <td>
                <ElButton
                  :disabled="loading"
                  :aria-label="`管理场地 ${city.cityName}`"
                  @click="choose(city)"
                  >管理场地</ElButton
                >
              </td>
            </tr>
          </tbody>
        </table>
        <div class="catalog-pagination">
          <ElButton :disabled="loading || page <= 1" @click="read(page - 1)">上一页城市</ElButton
          ><span>城市第 {{ page }} 页 · 共 {{ data.total }} 项</span
          ><ElButton :disabled="loading || page * 20 >= data.total" @click="read(page + 1)"
            >下一页城市</ElButton
          >
        </div>
      </section>
    </ReadState>
  </div>
</template>
