<script setup lang="ts">
import { ref, shallowRef, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { ElButton } from 'element-plus'
import ReadState from '../../competition/moderation/ReadState.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { useCatalogEditor } from './useCatalogEditor'
import type { AdminGame } from './api'
import AdminGamePlatformsPanel from '../game-platform-catalog/AdminGamePlatformsPanel.vue'
import './game-catalog.css'
const editor = useCatalogEditor()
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
const platformGame = shallowRef<AdminGame | null>(null)
async function closePlatforms() {
  platformGame.value = null
  await editor.reload()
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
  [() => session.user?.id, () => session.authGeneration, admin],
  () => {
    discard.value = false
    platformGame.value = null
    pendingRead = { next: 1, find: false }
  },
  { flush: 'sync' },
)
</script>
<template>
  <div class="page-container account-page game-catalog-page">
    <div class="breadcrumb">
      <RouterLink to="/account">个人中心</RouterLink><span>/</span><span>电竞游戏词典</span>
    </div>
    <h1>电竞游戏词典</h1>
    <p>
      人工核对游戏名称后录入。编码和编号长期保留，停用不会删除历史。管理平台和区服后，可按游戏维护位置与赛季。
    </p>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      :forbidden="!!session.user && !admin"
      @retry="editor.reload"
    >
      <template v-if="admin && data">
        <AdminGamePlatformsPanel
          v-if="platformGame"
          :key="platformGame.id"
          :game="platformGame"
          @close="closePlatforms"
        />
        <template v-else>
          <FeedbackAlert :message="message" :type="blocked ? 'error' : 'success'" />
          <section
            class="form-card catalog-list catalog-list--projects"
            aria-labelledby="catalog-list-heading"
          >
            <div class="catalog-heading">
              <h2 id="catalog-list-heading">全部游戏</h2>
              <ElButton :disabled="busy" @click="read()">重新读取词典</ElButton>
            </div>
            <form class="catalog-search" @submit.prevent="read(1, true)">
              <label for="catalog-search">按名称或编码搜索</label
              ><input
                id="catalog-search"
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
              没有匹配的游戏。请核对搜索词；正式词典须人工录入，不自动生成。
            </p>
            <table v-else>
              <caption class="sr-only">
                电竞游戏、启用状态和维护操作
              </caption>
              <thead>
                <tr>
                  <th scope="col">编码</th>
                  <th scope="col">游戏名称</th>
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
                        :aria-label="`管理平台 ${s.code}`"
                        @click="platformGame = { ...s }"
                        >管理平台</ElButton
                      >
                      <RouterLink
                        v-if="!busy && !blocked && !dirty"
                        :to="'/admin/matching-games/' + s.id + '/options'"
                        class="text-link"
                        >位置与赛季</RouterLink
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
                    ? '新增游戏'
                    : form.kind === 'name'
                      ? '修改名称'
                      : form.enabled
                        ? '启用游戏'
                        : '停用游戏'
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
                <label for="catalog-code">稳定编码</label
                ><input
                  id="catalog-code"
                  v-model="form.code"
                  maxlength="40"
                  :readonly="form.kind !== 'create'"
                  autocomplete="off"
                  aria-describedby="catalog-code-help"
                />
                <p id="catalog-code-help">
                  2～40位大写英文字母、数字或下划线，首位为字母；创建后不可修改或复用。
                </p>
                <template v-if="form.kind !== 'state'"
                  ><label for="catalog-name">游戏名称</label
                  ><input id="catalog-name" v-model="form.name" maxlength="60" required
                /></template>
                <p v-else>
                  将 {{ selected?.name }}（{{ selected?.code }}）设为{{
                    form.enabled ? '启用' : '停用'
                  }}；使用已读取版本 {{ selected?.version }}。
                </p>
                <label for="catalog-reason">操作理由</label
                ><textarea
                  id="catalog-reason"
                  v-model="form.reason"
                  maxlength="400"
                  rows="3"
                  required
                />
                <p>1～400字，保存到操作历史，不填写私密信息。新增默认停用；启用须另行确认。</p>
                <label class="catalog-confirm" for="catalog-confirm"
                  ><input
                    id="catalog-confirm"
                    v-model="confirmed"
                    type="checkbox"
                  />我已核对本次游戏和操作；提交后不自动重试</label
                >
                <ElButton type="primary" native-type="submit" :disabled="!canSave" :loading="busy"
                  >保存词典操作</ElButton
                >
              </fieldset>
            </form>
          </section>
        </template>
      </template>
    </ReadState>
  </div>
</template>
