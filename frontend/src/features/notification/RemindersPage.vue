<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { useSessionStore } from '../../stores/session'
import { displayTime } from '../../api/workspace'
import { useReminders, type Choices } from './reminders'
import '../../styles/workspace.css'
const session = useSessionStore()
const store = useReminders()
const options = [
  {
    key: 'deadline',
    label: '收藏赛事即将截止',
    note: '提醒 7 天内截止的公开赛事，按已审版本去重。已暂停报名、结束或取消的赛事不提醒。',
  },
  {
    key: 'matching',
    label: '有新的可评分招募',
    note: '按已有授权从知识创作、体育和电竞推荐中各取最多 3 支团队，按招募版本去重。不会新增授权，也不会自动入队。',
  },
  {
    key: 'review',
    label: '合作评价可以提交',
    note: '只提醒已准备并开放、你尚未提交评价的合作窗口。不透露对方是否已提交。',
  },
] as const
const selection = ref<Choices>({ deadline: false, matching: false, review: false })
const version = ref(0)
const dirty = computed(
  () =>
    store.settings &&
    options.some((item) => selection.value[item.key] !== store.settings?.[item.key]),
)
function reset() {
  const current = store.settings
  selection.value = {
    deadline: current?.deadline ?? false,
    matching: current?.matching ?? false,
    review: current?.review ?? false,
  }
  version.value = current?.version ?? 0
}
watch(
  () => store.settings,
  (current, previous) => {
    if (!previous || !current || current.version !== previous.version || !dirty.value) reset()
  },
  { immediate: true },
)
watch([() => session.user?.id, () => session.authGeneration], () => void store.refresh(true), {
  immediate: true,
})
function save() {
  if (dirty.value) void store.save(selection.value, version.value)
}
</script>
<template>
  <main class="page-container workspace">
    <h1>提醒设置</h1>
    <p>
      三项默认关闭。提醒只出现在本账号的站内通知里，不发送邮件或短信。关闭后不再产生相应提醒，已收到的消息仍保留。
    </p>
    <RouterLink v-if="!session.user" to="/login">请先登录</RouterLink>
    <template v-else>
      <form v-if="store.settings" class="sheet" @submit.prevent="save">
        <fieldset :disabled="store.busy">
          <legend>需要提醒的事项</legend>
          <label class="row" v-for="item in options" :key="item.key">
            <span
              ><strong>{{ item.label }}</strong
              ><small>{{ item.note }}</small></span
            >
            <input type="checkbox" :aria-label="item.label" v-model="selection[item.key]" />
          </label>
          <div class="toolbar">
            <button type="submit" class="primary" :disabled="!dirty">保存提醒设置</button>
            <button type="button" :disabled="!dirty" @click="reset">取消更改</button>
          </div>
        </fieldset>
      </form>
      <p v-if="store.busy" role="status">正在读取或检查提醒…</p>
      <p v-if="store.error" role="alert" class="problem">{{ store.error }}</p>
      <p v-if="store.feedback && !dirty" role="status">{{ store.feedback }}</p>
      <h2>检查记录</h2>
      <p>
        开启后，在登录、切换页面、回到网站或在页面上继续操作时按需检查。设置不变时每 15
        分钟最多检查一次，网站关闭期间不在后台运行。
      </p>
      <p v-if="store.settings?.lastCheckedAt">
        上次检查 {{ displayTime(store.settings.lastCheckedAt)
        }}<span v-if="store.settings.nextCheckAt">
          · 下次可检查 {{ displayTime(store.settings.nextCheckAt) }}</span
        >
      </p>
      <button :disabled="store.busy" @click="store.refresh(true)">重新读取并检查到期提醒</button>
    </template>
  </main>
</template>
<style scoped>
.row {
  cursor: pointer;
}
small {
  display: block;
  margin-top: 4px;
  max-width: 54em;
}
legend {
  font-size: 19px;
  font-weight: 600;
}
.workspace input[type='checkbox'] {
  width: 20px;
  height: 20px;
}
</style>
