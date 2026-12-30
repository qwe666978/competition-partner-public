<script setup lang="ts">
import { ref, watch } from 'vue'
import { http } from '../../api/http'
import { readData } from '../../api/workspace'
import { useWorkspaceAction } from '../../components/useWorkspaceAction'
import { usePageRead } from '../competition/moderation/usePageRead'
import '../../styles/workspace.css'

const props = defineProps<{ path: string; author?: boolean }>()
interface Setting {
  version: number
  sourceVersion: number
  enabled: boolean
  available: boolean
}
const page = usePageRead(() => readData<Setting>(props.path), {
  private: true,
  key: () => props.path,
})
const { data, error, loading, session, retry } = page
const { busy, perform, feedback, failed } = useWorkspaceAction(page)
const confirmed = ref(false)
watch(data, () => (confirmed.value = false))
async function save() {
  const old = data.value
  if (!confirmed.value || !old || busy.value || (!old.enabled && !old.available)) return
  const body = {
    expectedVersion: old.version,
    expectedSourceVersion: old.sourceVersion,
    enabled: !old.enabled,
    confirmed: true,
  }
  confirmed.value = false
  await perform(
    () => http.put(props.path, body),
    old.enabled ? '已停止计入公开汇总。' : '授权已保存，达到全部条件后才会展示汇总。',
  )
}
</script>
<template>
  <div v-if="session.user" class="workspace summary-switch">
    <h3>{{ author ? '允许这条评分计入对方的公开汇总' : '在我的公开履历显示合作评价汇总' }}</h3>
    <p>
      仅计入已到展示时间且获双方同意的评分。至少 3 名不同队友、2
      支团队，才展示五维均分及样本量。不会公开单条分数、身份或私有说明。
    </p>
    <p v-if="loading">正在读取授权…</p>
    <p v-else-if="error" role="alert">{{ error }} <button @click="retry">重试</button></p>
    <template v-else-if="data">
      <p>
        当前{{ data.enabled ? '已允许' : '未允许' }}。{{
          author ? '撤回对方展示授权后需重新同意。' : '关闭公开页后需重新同意。'
        }}
      </p>
      <p v-if="!data.available && !data.enabled">
        {{ author ? '请先授权向对方展示五维并重新读取。' : '请先开启公开页并重新读取。' }}
      </p>
      <form v-else @submit.prevent="save">
        <div class="toolbar">
          <label
            ><input type="checkbox" v-model="confirmed" :disabled="busy" />确认{{
              data.enabled ? '撤回' : '开启'
            }}此项授权</label
          >
          <button :disabled="busy || !confirmed" class="primary">
            {{ data.enabled ? '撤回汇总授权' : '开启汇总授权' }}
          </button>
        </div>
      </form>
    </template>
    <p role="status" :class="failed ? 'problem' : 'success'">{{ feedback }}</p>
  </div>
</template>
<style scoped>
.summary-switch {
  margin: 20px 0 0;
  border-top: 1px solid #dae1ec;
  padding: 20px 0 0;
}
</style>
