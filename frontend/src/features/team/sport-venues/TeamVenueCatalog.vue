<script setup lang="ts">
import { onBeforeUnmount, reactive, ref, watch } from 'vue'
import { ElButton } from 'element-plus'
import { venueSettingsApi as api } from '../../user/sport-venues/api'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import type { City, Venue } from './model'
const props = defineProps<{ teamId: string; city: City | null; ids: string[]; disabled: boolean }>()
const emit = defineEmits<{
  city: [value: Omit<City, 'enabled'>]
  toggle: [venue: Venue]
  catalog: [city: string, venues: Venue[]]
  busy: [value: boolean]
  unavailable: [value: boolean]
}>()
const cityPage = ref(1),
  cityKeyword = ref(''),
  citySearch = ref(''),
  venuePage = ref(1),
  venueKeyword = ref(''),
  venueSearch = ref('')
const cities = reactive(
  usePageRead(() => api.cities(cityPage.value, cityKeyword.value), {
    private: true,
    key: () => `${props.teamId}/${cityPage.value}/${cityKeyword.value}`,
  }),
)
const venues = reactive(
  usePageRead(
    () =>
      props.city
        ? api.catalog(props.city.id, venuePage.value, venueKeyword.value)
        : Promise.resolve(null),
    {
      private: true,
      key: () => `${props.teamId}/${props.city?.id}/${venuePage.value}/${venueKeyword.value}`,
    },
  ),
)
watch(
  () => props.city?.id,
  () => {
    venuePage.value = 1
    venueKeyword.value = venueSearch.value = ''
    emit('unavailable', false)
  },
  { flush: 'sync' },
)
watch(
  () => venues.data,
  (value) => {
    if (value && props.city) {
      emit(
        'catalog',
        props.city.id,
        value.items.map((v) => ({ ...v, enabled: true })),
      )
      emit('unavailable', false)
    }
  },
)
watch(
  () => venues.status,
  (status) => {
    if (status === 404) emit('unavailable', true)
  },
)
watch(
  () => cities.loading || venues.loading,
  (value) => emit('busy', value),
  { immediate: true },
)
onBeforeUnmount(() => emit('busy', false))
function findCity() {
  if (cityPage.value === 1 && cityKeyword.value === citySearch.value.trim()) void cities.reload()
  else {
    cityPage.value = 1
    cityKeyword.value = citySearch.value.trim()
  }
}
function findVenue() {
  if (venuePage.value === 1 && venueKeyword.value === venueSearch.value.trim()) void venues.reload()
  else {
    venuePage.value = 1
    venueKeyword.value = venueSearch.value.trim()
  }
}
</script>
<template>
  <div class="team-venue-catalog">
    <h3>选择启用城市</h3>
    <div class="sport-search">
      <label for="team-venue-city-search">搜索地区或城市</label
      ><input
        id="team-venue-city-search"
        v-model="citySearch"
        maxlength="60"
        @keydown.enter.prevent="findCity"
      /><ElButton :disabled="disabled || cities.loading" @click="findCity">查找城市</ElButton>
    </div>
    <ReadState
      :loading="cities.loading"
      :error="cities.error"
      :status="cities.status"
      @retry="cities.retry"
    >
      <template v-if="cities.data">
        <p v-if="!cities.data.items.length">没有匹配的启用城市；可调整搜索或联系管理员核对。</p>
        <ul class="team-venue-city-options">
          <li v-for="c in cities.data.items" :key="c.id">
            {{ c.regionName }} · {{ c.cityName }}
            <ElButton :disabled="disabled" @click="emit('city', c)"
              >选择城市 {{ c.cityName }}</ElButton
            >
          </li>
        </ul>
        <div class="sport-pagination">
          <ElButton :disabled="disabled || cityPage <= 1" @click="cityPage--">上一页城市</ElButton
          ><span>城市第 {{ cityPage }} 页 · 共 {{ cities.data.total }} 项</span
          ><ElButton :disabled="disabled || cityPage * 20 >= cities.data.total" @click="cityPage++"
            >下一页城市</ElButton
          >
        </div>
      </template>
    </ReadState>
    <template v-if="city">
      <h3>选择同城场地</h3>
      <p>
        本次城市：{{ city.regionName }} ·
        {{ city.cityName }}。接受任一场地，最多5项；查询、翻页不会改变已选项。
      </p>
      <div class="sport-search">
        <label for="team-venue-search">搜索场地</label
        ><input
          id="team-venue-search"
          v-model="venueSearch"
          maxlength="60"
          @keydown.enter.prevent="findVenue"
        /><ElButton :disabled="disabled || venues.loading" @click="findVenue">查找场地</ElButton>
      </div>
      <ReadState
        :loading="venues.loading"
        :error="venues.error"
        :status="venues.status"
        @retry="venues.retry"
      >
        <template v-if="venues.data">
          <p v-if="!venues.data.items.length">
            没有匹配的启用场地；已选内容保留，可调整搜索或清空声明。
          </p>
          <ul class="sport-options">
            <li v-for="v in venues.data.items" :key="v.id">
              <label class="sport-check"
                ><input
                  type="checkbox"
                  :value="v.id"
                  :checked="ids.includes(v.id)"
                  :disabled="disabled || (!ids.includes(v.id) && ids.length >= 5)"
                  @change="emit('toggle', { ...v, enabled: true })"
                />{{ v.name }} · {{ v.code }}</label
              >
            </li>
          </ul>
          <div class="sport-pagination">
            <ElButton :disabled="disabled || venuePage <= 1" @click="venuePage--"
              >上一页场地</ElButton
            ><span>场地第 {{ venuePage }} 页 · 共 {{ venues.data.total }} 项</span
            ><ElButton
              :disabled="disabled || venuePage * 20 >= venues.data.total"
              @click="venuePage++"
              >下一页场地</ElButton
            >
          </div>
        </template>
      </ReadState>
    </template>
    <p v-else>尚未选择本次城市；不会自动采用旧城市文字。</p>
  </div>
</template>
