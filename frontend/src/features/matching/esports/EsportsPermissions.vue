<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { http } from '../../../api/http'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { useWorkspaceAction } from '../../../components/useWorkspaceAction'
import { getData, keys, sources, type Permissions } from './api'
const page = usePageRead(() => getData<Permissions>('/me/game-permissions'), { private: true })
const { session, data, loading, error, status, retry } = page
const { busy, feedback, failed, perform } = useWorkspaceAction(page)
const form = ref<Permissions['fields']>()
const confirmed = ref(false)
watch(data, (v) => {
  form.value = v ? globalThis.structuredClone(v.fields) : undefined
  confirmed.value = false
})
const dirty = computed(() => JSON.stringify(data.value?.fields) !== JSON.stringify(form.value))
defineExpose({ dirty })
function changeUse(key: keyof Permissions['fields']) {
  confirmed.value = false
  if (form.value && !form.value[key].use) form.value[key].share = false
}
async function save() {
  if (!form.value || !confirmed.value || !dirty.value || !data.value) return
  const expectedVersion = data.value.version
  const fields = Object.fromEntries(
    keys.map((k) => [
      k,
      {
        expectedSourceVersion: form.value![k].sourceVersion,
        use: form.value![k].use,
        share: form.value![k].share,
      },
    ]),
  )
  await perform(
    () => http.put('/me/game-permissions', { expectedVersion, confirmed: true, fields }),
    '电竞推荐授权已保存。',
  )
}
</script>
<template>
  <ReadState
    :login="!session.user"
    :loading="loading"
    :error="error"
    :status="status"
    @retry="retry"
  />
  <form v-if="data && form && !error && !loading" class="sheet" @submit.prevent="save">
    <h2>谁可以使用这些资料</h2>
    <p>
      用于推荐后，你可以核对自己的适配结果。再选择“队长可用摘要”，符合条件的队长才可据此排序。队长看不到你的原始时段、区服或段位。
    </p>
    <p>
      想让队长找到你，还需自行开启<RouterLink to="/account/discovery-settings"
        >被发现与邀请</RouterLink
      >。关闭下表选项会保留私人填写。
    </p>
    <fieldset :disabled="busy">
      <table>
        <thead>
          <tr>
            <th>资料</th>
            <th>用于推荐</th>
            <th>队长可用摘要</th>
            <th>前置授权</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="key in keys" :key="key">
            <td>{{ sources[key][0] }}</td>
            <td>
              <input
                v-model="form[key].use"
                type="checkbox"
                :aria-label="sources[key][0] + '用于推荐'"
                :disabled="!form[key].canUse"
                @change="changeUse(key)"
              />
            </td>
            <td>
              <input
                v-model="form[key].share"
                type="checkbox"
                :aria-label="sources[key][0] + '队长可用摘要'"
                :disabled="!form[key].use || !form[key].canShare"
                @change="confirmed = false"
              />
            </td>
            <td>
              <RouterLink v-if="sources[key][1]" :to="sources[key][1]">{{
                !form[key].canUse ? '先允许使用' : !form[key].canShare ? '还需允许展示' : '查看设置'
              }}</RouterLink
              ><span v-else class="muted">单独设置</span>
            </td>
          </tr>
        </tbody>
      </table>
      <p class="muted">
        变更前置授权后，请回来重新确认对应项目。已有的单岗位核对授权仍按原范围生效。
      </p>
      <label class="choice"
        ><input v-model="confirmed" type="checkbox" />我已核对用于推荐和队长摘要的范围</label
      >
      <div class="toolbar">
        <button class="primary" :disabled="!confirmed || !dirty">保存推荐授权</button>
        <button type="button" @click="retry">重新读取</button>
      </div>
    </fieldset>
  </form>
  <p role="status" :class="failed ? 'problem' : 'success'">{{ feedback }}</p>
</template>
