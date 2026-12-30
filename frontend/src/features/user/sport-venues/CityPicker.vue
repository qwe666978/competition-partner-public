<script setup lang="ts">
import { reactive, ref } from 'vue'
import { ElButton } from 'element-plus'
import ReadState from '../../competition/moderation/ReadState.vue'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { venueSettingsApi as api, type City } from './api'
defineProps<{ disabled: boolean }>()
const emit = defineEmits<{ select: [city: Omit<City, 'enabled'>] }>()
const n = ref(1),
  keyword = ref(''),
  search = ref('')
const page = reactive(
  usePageRead(() => api.cities(n.value, keyword.value), {
    private: true,
    key: () => `${n.value}/${keyword.value}`,
  }),
)
function find() {
  if (n.value === 1 && keyword.value === search.value.trim()) void page.reload()
  else {
    n.value = 1
    keyword.value = search.value.trim()
  }
}
</script>
<template>
  <section class="form-card sport-settings-section" aria-labelledby="venue-cities-title">
    <h2 id="venue-cities-title">为新城市填写</h2>
    <p>只列启用城市；查询不自动保存，也不推断你的住址或其他城市偏好。</p>
    <div class="sport-search">
      <label for="venue-city-search">搜索地区或城市</label
      ><input
        id="venue-city-search"
        v-model="search"
        maxlength="60"
        :disabled="disabled"
        @keydown.enter.prevent="find"
      /><ElButton :disabled="disabled || page.loading" @click="find">查找城市</ElButton>
    </div>
    <ReadState
      :loading="page.loading || page.session.loading"
      :error="page.error || page.session.error"
      :status="page.status"
      :login="!page.session.user && !page.session.error"
      @retry="page.retry"
    >
      <template v-if="page.data"
        ><p v-if="!page.data.items.length">没有匹配的启用城市；可调整搜索或联系管理员核对词典。</p>
        <ul class="venue-city-options">
          <li v-for="city in page.data.items" :key="city.id">
            {{ city.regionName }} · {{ city.cityName }}
            <ElButton :disabled="disabled" @click="emit('select', city)"
              >填写场地 {{ city.cityName }}</ElButton
            >
          </li>
        </ul>
        <div class="sport-pagination">
          <ElButton :disabled="disabled || page.loading || n <= 1" @click="n--">上一页城市</ElButton
          ><span>城市第 {{ n }} 页 · 共 {{ page.data.total }} 项</span
          ><ElButton :disabled="disabled || page.loading || n * 20 >= page.data.total" @click="n++"
            >下一页城市</ElButton
          >
        </div></template
      >
    </ReadState>
  </section>
</template>
