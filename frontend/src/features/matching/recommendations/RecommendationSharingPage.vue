<script setup lang="ts">
import { useSettingsLeave } from '../../user/useSettingsLeave'
import { reactive, ref, watch } from 'vue'
import { http, errorMessage } from '../../../api/http'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
const fields = {
  PROJECT: '运动项目意愿',
  POSITION: '运动位置意愿',
  LEVEL: '自述运动水平',
  TIME: '共同时间',
  VENUE: '自述可达场地',
}
type Key = keyof typeof fields
interface Settings {
  version: number
  fields: Record<Key, { selected: boolean; effective: boolean; useEnabled: boolean }>
}
const selection = reactive<Record<Key, boolean>>({
  PROJECT: false,
  POSITION: false,
  LEVEL: false,
  TIME: false,
  VENUE: false,
})
const confirmed = ref(false),
  saving = ref(false),
  message = ref('')
const page = usePageRead(
  async () => (await http.get<{ data: Settings }>('/me/recommendation-sharing')).data.data,
  { private: true },
)
const { session, data, loading, error, status, retry } = page
watch(data, (value) => {
  for (const key of Object.keys(fields) as Key[])
    selection[key] = value?.fields[key].selected ?? false
  confirmed.value = false
  message.value = ''
})
useSettingsLeave(
  () => saving.value,
  () =>
    !!data.value &&
    (Object.keys(fields) as Key[]).some(
      (key) => selection[key] !== data.value?.fields[key].selected,
    ),
)
async function save() {
  if (!data.value || !confirmed.value || saving.value) return
  const identity = page.capture()
  saving.value = true
  message.value = ''
  try {
    await http.put('/me/recommendation-sharing', {
      expectedVersion: data.value.version,
      confirmed: true,
      fields: { ...selection },
    })
    if (page.current(identity)) {
      await page.reload()
      if (page.current(identity)) message.value = '体育摘要授权已保存。'
    }
  } catch (cause) {
    if (page.current(identity)) message.value = errorMessage(cause)
  } finally {
    saving.value = false
  }
}
</script>
<template>
  <main class="page-container account-page">
    <h1>体育推荐摘要授权</h1>
    <p>
      默认全部关闭。只有对应匹配使用授权有效且再次明确确认，才允许队长根据这一项计算与排序。不会公开原始资料、精确位置、材料或联系方式。
    </p>
    <p>
      撤回或变更对应使用授权会使原展示授权失效；重新开启使用不自动恢复展示，需回到本页重新确认。
    </p>
    <ReadState
      :loading="loading"
      :error="error"
      :status="status"
      :login="!session.user"
      @retry="retry"
    />
    <form v-if="data && session.user && !loading && !error" @submit.prevent="save">
      <fieldset :disabled="saving">
        <legend>逐项选择</legend>
        <p v-for="(name, key) in fields" :key="key">
          <label
            ><input
              v-model="selection[key]"
              type="checkbox"
              :disabled="!data.fields[key].useEnabled && !selection[key]"
            />{{ name }}</label
          >
          ·
          {{
            data.fields[key].effective
              ? '当前有效'
              : data.fields[key].selected
                ? '原授权已失效，需重新确认'
                : '未授权'
          }}<span v-if="!data.fields[key].useEnabled">（先开启对应使用授权，仍可取消本项）</span>
        </p>
        <p>
          <label><input v-model="confirmed" type="checkbox" />我明确确认以上选择及展示用途</label>
        </p>
        <button :disabled="!confirmed || saving">保存体育摘要授权</button>
      </fieldset>
    </form>
    <p role="status">{{ message }}</p>
  </main>
</template>
