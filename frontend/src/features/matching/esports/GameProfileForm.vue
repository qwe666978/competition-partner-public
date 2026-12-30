<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { http } from '../../../api/http'
import { useWorkspaceAction } from '../../../components/useWorkspaceAction'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { catalogPath, getData, type Mode, type Catalog, type Profile } from './api'
const page = usePageRead(
  async () => {
    const profiles = await getData<Profile[]>('/me/game-profiles')
    const ids = [
      ...new Set(profiles.filter((p) => p.context.selectable).map((p) => p.context.gameId)),
    ]
    const catalogs = await Promise.all(ids.map((game) => getData<Catalog>(catalogPath(game))))
    return { profiles, catalogs }
  },
  { private: true },
)
const { session, data, loading, error, status, retry } = page
const { busy, feedback, failed, perform } = useWorkspaceAction(page)
const region = ref('')
const profile = computed(() =>
  data.value?.profiles.find((p) => p.context.regionId === region.value),
)
const catalog = computed(() =>
  data.value?.catalogs.find((g) => g.gameId === profile.value?.context.gameId),
)
const season = computed(() => catalog.value?.seasons[0])
const roleMode = ref<Mode>('UNKNOWN'),
  roles = ref<string[]>([]),
  tier = ref<number | null>(null),
  confirmed = ref(false)
const initial = ref('')
const form = computed(() => JSON.stringify([roleMode.value, [...roles.value].sort(), tier.value]))
const dirty = computed(() => !!profile.value && initial.value !== form.value)
defineExpose({ dirty })
watch(data, (next) => {
  if (!next?.profiles.some((p) => p.context.regionId === region.value))
    region.value = next?.profiles[0]?.context.regionId ?? ''
})
watch(profile, (p) => {
  roleMode.value = p?.roleMode ?? 'UNKNOWN'
  roles.value = p?.roles.filter((r) => r.enabled).map((r) => r.id) ?? []
  // 切换赛季后不按相同数字换算旧段位。
  tier.value = p && p.seasonId === season.value?.id ? p.tier : null
  confirmed.value = false
  initial.value = form.value
})
watch(form, () => (confirmed.value = false))
function changeRegion(event: Event) {
  const el = event.target as globalThis.HTMLSelectElement
  if (dirty.value && !globalThis.confirm('切换区服会放弃未保存的修改，继续吗？')) {
    el.value = region.value
    return
  }
  region.value = el.value
  feedback.value = ''
}
const canSave = computed(
  () =>
    !!profile.value?.context.selectable &&
    confirmed.value &&
    (roleMode.value !== 'SELECTED' || (roles.value.length >= 1 && roles.value.length <= 5)) &&
    (dirty.value || !profile.value.current),
)
async function save(clear = false) {
  const p = profile.value
  if (!p || (!clear && !canSave.value)) return
  if (clear && !globalThis.confirm('清空这个区服的位置意愿和段位？其他区服和授权将保留。')) return
  const body = {
    expectedVersion: p.version,
    confirmed: true,
    roleMode: clear ? 'UNKNOWN' : roleMode.value,
    roleIds: !clear && roleMode.value === 'SELECTED' ? roles.value : [],
    seasonId: !clear && tier.value ? season.value?.id : null,
    tier: clear ? null : tier.value,
  }
  await perform(
    () => http.put('/me/game-profiles/' + p.context.regionId, body),
    clear ? '已清空本区服资料。' : '已保存到私人资料。推荐用哪些信息仍由你授权。',
  )
}
</script>
<template>
  <div class="toolbar">
    <RouterLink to="/account/personal-game">选择游戏</RouterLink>
    <RouterLink to="/account/game-platforms">选择平台</RouterLink>
    <RouterLink to="/account/game-regions">选择区服</RouterLink>
    <RouterLink to="/account/matching-profile">设置训练时间和目标</RouterLink>
  </div>
  <ReadState
    :loading="loading"
    :error="error"
    :status="status"
    :login="!session.user"
    @retry="retry"
  />
  <section v-if="data && !loading && !error" class="sheet">
    <template v-if="!data.profiles.length"
      ><h2>还没有可填写的区服</h2>
      <p>依次选好游戏、平台和区服。每个区服单独记录位置和段位，资料默认仅自己可见。</p>
      <RouterLink class="action" to="/account/personal-game">从选择游戏开始</RouterLink></template
    >
    <form v-else-if="profile" @submit.prevent="save()">
      <h2>区服资料</h2>
      <p>根据你的实际意愿填写。段位由你自述，只和同一游戏、同一赛季的岗位比较。</p>
      <fieldset :disabled="busy">
        <label class="field"
          >当前区服<select :value="region" @change="changeRegion">
            <option
              v-for="p in data.profiles"
              :key="p.context.regionId"
              :value="p.context.regionId"
            >
              {{ p.context.game }} / {{ p.context.platform }} / {{ p.context.region
              }}{{ p.context.selectable ? '' : '（已停用或移除）' }}
            </option>
          </select></label
        >
        <div v-if="profile.version" class="callout">
          已保存 ·
          {{
            profile.roleMode === 'ANY'
              ? '位置均可'
              : profile.roles.map((r) => r.name).join('、') || '未选位置'
          }}
          · {{ profile.season ?? '未填赛季' }} {{ profile.tierName }}
        </div>
        <p v-if="!profile.current" class="problem">
          原填写有停用或已变更的选项。旧资料保留，重新选择后才会更新。
        </p>
        <template v-if="profile.context.selectable">
          <div class="fields">
            <label class="field"
              >位置意愿<select v-model="roleMode">
                <option value="UNKNOWN">未填写</option>
                <option value="ANY">位置均可</option>
                <option value="SELECTED">指定位置</option>
              </select></label
            >
            <label v-if="season" class="field"
              >{{ season.name }} · 当前段位<select v-model="tier">
                <option :value="null">未填写</option>
                <option v-for="(name, i) in season.tiers" :key="i" :value="i + 1">
                  {{ name }}
                </option>
              </select></label
            >
            <p v-else>游戏尚未启用赛季，请联系本机管理员。</p>
          </div>
          <fieldset v-if="roleMode === 'SELECTED'">
            <legend>选择 1 至 5 个位置</legend>
            <div class="toolbar">
              <label class="choice" v-for="role in catalog?.roles" :key="role.id"
                ><input
                  v-model="roles"
                  type="checkbox"
                  :value="role.id"
                  :disabled="roles.length >= 5 && !roles.includes(role.id)"
                />{{ role.name }}</label
              >
              <span v-if="!catalog?.roles.length">该游戏暂无启用位置。</span>
            </div>
          </fieldset>
          <label class="choice"
            ><input v-model="confirmed" type="checkbox" />我已核对区服、位置和当前赛季</label
          >
        </template>
        <div class="toolbar">
          <button v-if="profile.context.selectable" class="primary" :disabled="!canSave">
            保存私人资料
          </button>
          <button
            v-if="profile.roleMode !== 'UNKNOWN' || profile.seasonId"
            type="button"
            @click="save(true)"
          >
            清空本区服
          </button>
          <button type="button" @click="retry">重新读取</button>
        </div>
      </fieldset>
    </form>
  </section>
  <p role="status" :class="failed ? 'problem' : 'success'">{{ feedback }}</p>
</template>
