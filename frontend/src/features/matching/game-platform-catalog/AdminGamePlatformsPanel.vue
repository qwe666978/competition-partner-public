<script setup lang="ts">
import { ref, shallowRef, toRef, watch } from 'vue'
import { ElButton } from 'element-plus'
import ReadState from '../../competition/moderation/ReadState.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { usePlatformEditor } from './usePlatformEditor'
import type { AdminGame } from '../game-catalog/api'
import type { AdminPlatform } from './api'
import AdminGameRegionsPanel from '../game-region-catalog/AdminGameRegionsPanel.vue'
import '../game-catalog/game-catalog.css'
const props = defineProps<{ game: AdminGame }>()
const emit = defineEmits<{ close: [] }>()
const editor = usePlatformEditor(toRef(props, 'game'))
const {
  session,
  admin,
  data,
  loading,
  busy,
  blocked,
  confirmed,
  error,
  message,
  status,
  page,
  search,
  selected,
  form,
  dirty,
  canSave,
} = editor
const discard = ref(false)
const leave = ref(false)
const regionPlatform = shallowRef<AdminPlatform | null>(null)
function openRegions(platform: AdminPlatform) {
  if (
    busy.value ||
    loading.value ||
    blocked.value ||
    dirty.value ||
    !admin.value ||
    !data.value?.items.includes(platform)
  )
    return
  regionPlatform.value = { ...platform }
}
async function closeRegions() {
  regionPlatform.value = null
  await editor.reload()
}
function close() {
  if (busy.value || loading.value) return
  if (dirty.value || blocked.value) leave.value = true
  else emit('close')
}
let pendingRead = { next: 1, find: false }
async function read(next = page.value, find = false) {
  if (busy.value || loading.value) return
  if (dirty.value) {
    pendingRead = { next, find }
    discard.value = true
    return
  }
  await executeRead(next, find)
}
async function executeRead(next: number, find: boolean) {
  discard.value = false
  if (find) {
    editor.keyword.value = search.value.trim()
    page.value = 1
  } else page.value = next
  await editor.reload()
}
watch(
  [() => session.user?.id, () => session.authGeneration, admin, () => props.game.id],
  () => {
    discard.value = false
    leave.value = false
    regionPlatform.value = null
    pendingRead = { next: 1, find: false }
  },
  { flush: 'sync' },
)
</script>
<template>
  <section
    class="game-platform-panel"
    :aria-labelledby="regionPlatform ? 'region-heading' : 'platform-heading'"
  >
    <AdminGameRegionsPanel
      v-if="regionPlatform"
      :key="regionPlatform.id"
      :game="game"
      :platform="regionPlatform"
      @close="closeRegions"
    />
    <template v-else>
      <div class="catalog-heading">
        <h2 id="platform-heading">游戏平台</h2>
        <ElButton :disabled="busy || loading" @click="close">返回游戏词典</ElButton>
      </div>
      <p>
        所属游戏：{{ game.name }}（{{ game.code }}）。最近读取的游戏状态：{{
          game.enabled ? '已启用' : '已停用'
        }}。
      </p>
      <p>
        编码仅在该游戏内唯一，创建后不能改归属、改编码或删除。平台自身启用不代表当前可选，实际须游戏与平台同时启用；停用游戏仍可维护平台。
      </p>
      <p>平台表示本游戏的参赛或联机平台项；不凭设备或发行渠道名称推断跨平台互通。</p>
      <section v-if="leave" role="alert" class="catalog-discard">
        <p>返回会放弃当前输入，不能撤销服务器可能已完成的操作。</p>
        <ElButton @click="emit('close')">确认放弃并返回</ElButton>
        <ElButton @click="leave = false">继续维护平台</ElButton>
      </section>
      <ReadState
        :loading="loading || session.loading"
        :error="error || session.error"
        :status="status"
        :login="!session.user && !session.error"
        :forbidden="!!session.user && !admin"
        @retry="editor.reload"
      >
        <template v-if="admin && data">
          <FeedbackAlert :message="message" :type="blocked ? 'error' : 'success'" />
          <section class="form-card catalog-list" aria-labelledby="catalog-list-heading">
            <div class="catalog-heading">
              <h2 id="catalog-list-heading">全部平台</h2>
              <ElButton :disabled="busy" @click="read()">重新读取词典</ElButton>
            </div>
            <form class="catalog-search" @submit.prevent="read(1, true)">
              <label for="platform-search">按名称或编码搜索</label
              ><input
                id="platform-search"
                v-model="search"
                maxlength="60"
                :disabled="busy"
              /><ElButton native-type="submit" :disabled="busy">搜索词典</ElButton>
            </form>
            <section v-if="discard" role="alert" class="catalog-discard">
              <p>继续读取会放弃当前输入和选择；不能撤销服务器可能已完成的操作。</p>
              <ElButton @click="executeRead(pendingRead.next, pendingRead.find)"
                >确认放弃并重新读取</ElButton
              ><ElButton @click="discard = false">保留当前输入</ElButton>
            </section>
            <p v-if="!data.items.length" role="status">
              没有匹配的平台。请核对搜索词；正式词典须人工录入，不自动生成。
            </p>
            <table v-else>
              <caption class="sr-only">
                游戏平台、启用状态和维护操作
              </caption>
              <thead>
                <tr>
                  <th scope="col">编码</th>
                  <th scope="col">平台名称</th>
                  <th scope="col">状态</th>
                  <th scope="col">版本</th>
                  <th scope="col">操作</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="s in data.items" :key="s.id">
                  <td>{{ s.code }}</td>
                  <td>{{ s.name }}</td>
                  <td>{{ s.enabled ? '已启用' : '已停用' }}</td>
                  <td>{{ s.version }}</td>
                  <td class="catalog-actions">
                    <div class="catalog-project-actions">
                      <ElButton
                        :disabled="busy || blocked || dirty"
                        :aria-label="`改名 ${s.code}`"
                        @click="editor.choose(s, 'name')"
                        >改名</ElButton
                      ><ElButton
                        :disabled="busy || blocked || dirty"
                        :aria-label="`${s.enabled ? '停用' : '启用'} ${s.code}`"
                        @click="editor.choose(s, 'state')"
                        >{{ s.enabled ? '停用' : '启用' }}</ElButton
                      ><ElButton
                        :disabled="busy || blocked || dirty"
                        :aria-label="`管理区服 ${s.code}`"
                        @click="openRegions(s)"
                        >管理区服</ElButton
                      >
                    </div>
                  </td>
                </tr>
              </tbody>
            </table>
            <div class="catalog-pagination">
              <ElButton :disabled="busy || dirty || page <= 1" @click="read(page - 1)"
                >上一页</ElButton
              ><span>第 {{ page }} 页 · 共 {{ data.total }} 项</span
              ><ElButton
                :disabled="busy || dirty || page * 20 >= data.total"
                @click="read(page + 1)"
                >下一页</ElButton
              >
            </div>
          </section>
          <section class="form-card catalog-editor" aria-labelledby="catalog-editor-heading">
            <div class="catalog-heading">
              <h2 id="catalog-editor-heading">
                {{
                  form.kind === 'create'
                    ? '新增平台'
                    : form.kind === 'name'
                      ? '修改名称'
                      : form.enabled
                        ? '启用平台'
                        : '停用平台'
                }}
              </h2>
              <ElButton v-if="dirty && !blocked" :disabled="busy" @click="editor.cancel"
                >放弃编辑</ElButton
              >
            </div>
            <p v-if="blocked" role="alert">
              本次操作不能再次提交。请重新读取并按原编码核对结果，再决定下一步。
            </p>
            <form @submit.prevent="editor.save">
              <fieldset :disabled="busy || blocked">
                <legend class="sr-only">维护操作内容</legend>
                <label for="platform-code">稳定编码</label
                ><input
                  id="platform-code"
                  v-model="form.code"
                  maxlength="40"
                  :readonly="form.kind !== 'create'"
                  autocomplete="off"
                  aria-describedby="platform-code-help"
                />
                <p id="platform-code-help">
                  2～40位大写英文字母、数字或下划线，首位为字母；创建后不可修改或复用。
                </p>
                <template v-if="form.kind !== 'state'"
                  ><label for="platform-name">平台名称</label
                  ><input id="platform-name" v-model="form.name" maxlength="60" required
                /></template>
                <p v-else>
                  将 {{ selected?.name }}（{{ selected?.code }}）设为{{
                    form.enabled ? '启用' : '停用'
                  }}；使用已读取版本 {{ selected?.version }}。
                </p>
                <label for="platform-reason">操作理由</label
                ><textarea
                  id="platform-reason"
                  v-model="form.reason"
                  maxlength="400"
                  rows="3"
                  required
                />
                <p>1～400字，保存到操作历史，不填写私密信息。新增默认停用；启用须另行确认。</p>
                <label class="catalog-confirm" for="platform-confirm"
                  ><input
                    id="platform-confirm"
                    v-model="confirmed"
                    type="checkbox"
                  />我已核对本次平台和操作；提交后不自动重试</label
                >
                <ElButton type="primary" native-type="submit" :disabled="!canSave" :loading="busy"
                  >保存词典操作</ElButton
                >
              </fieldset>
            </form>
          </section>
        </template>
      </ReadState>
    </template>
  </section>
</template>
