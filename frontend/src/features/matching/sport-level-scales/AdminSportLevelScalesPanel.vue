<script setup lang="ts">
import { ref, toRef, watch } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import { ElButton } from 'element-plus'
import ReadState from '../../competition/moderation/ReadState.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import type { AdminSport } from '../sport-catalog/api'
import { useScaleEditor } from './useScaleEditor'
import ScaleDefinitionFields from './ScaleDefinitionFields.vue'
import '../sport-catalog/sport-catalog.css'
import './sport-level-scales.css'
const props = defineProps<{ sport: AdminSport }>()
const emit = defineEmits<{ close: [] }>()
const editor = useScaleEditor(toRef(props, 'sport'))
const {
  session,
  admin,
  data,
  selected,
  form,
  loading,
  busy,
  blocked,
  confirmed,
  error,
  message,
  status,
  page,
  search,
  dirty,
  canSave,
} = editor
const discard = ref(false),
  leave = ref(false)
let pendingRead = { next: 1, find: false }
function close() {
  if (busy.value || loading.value) return
  if (dirty.value || blocked.value) leave.value = true
  else emit('close')
}
async function read(next = page.value, find = false) {
  if (busy.value || loading.value) return
  if (dirty.value || blocked.value) {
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
  [() => session.user?.id, () => session.authGeneration, admin, () => props.sport.id],
  () => {
    discard.value = leave.value = false
    pendingRead = { next: 1, find: false }
  },
  { flush: 'sync' },
)
onBeforeRouteLeave(() =>
  busy.value || loading.value
    ? false
    : !(dirty.value || blocked.value) ||
      globalThis.confirm('离开会放弃当前量表输入，不能撤销服务器可能已完成的操作。是否离开？'),
)
</script>
<template>
  <section class="sport-level-scales" aria-labelledby="scale-heading">
    <div class="catalog-heading">
      <h2 id="scale-heading">运动水平量表</h2>
      <ElButton :disabled="busy || loading" @click="close">返回项目词典</ElButton>
    </div>
    <p>
      所属项目：{{ sport.name }}（{{ sport.code }}）；最近读取的项目状态：{{
        sport.enabled ? '已启用' : '已停用'
      }}。
    </p>
    <p>
      同项目最多启用一版，切换前须明确停用旧版。量表不跨项目或版本自动换算，本人自评和岗位要求使用同一启用版本时才可核对等级。
    </p>
    <section v-if="leave" role="alert" class="catalog-discard">
      <p>返回会放弃当前输入，不能撤销服务器可能已完成的操作。</p>
      <ElButton @click="emit('close')">确认放弃并返回</ElButton
      ><ElButton @click="leave = false">继续维护量表</ElButton>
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
        <section class="form-card catalog-list scale-list" aria-labelledby="scale-list-heading">
          <div class="catalog-heading">
            <h2 id="scale-list-heading">全部量表版本</h2>
            <ElButton :disabled="busy" @click="read()">重新读取量表</ElButton>
          </div>
          <form class="catalog-search" @submit.prevent="read(1, true)">
            <label for="scale-search">按量表名称或编码搜索</label
            ><input id="scale-search" v-model="search" maxlength="60" :disabled="busy" /><ElButton
              native-type="submit"
              :disabled="busy"
              >搜索量表</ElButton
            >
          </form>
          <section v-if="discard" role="alert" class="catalog-discard">
            <p>继续读取会放弃当前输入和选择；请按原编码核对可能已完成的操作。</p>
            <ElButton @click="executeRead(pendingRead.next, pendingRead.find)"
              >确认放弃并重新读取</ElButton
            ><ElButton @click="discard = false">保留当前输入</ElButton>
          </section>
          <p v-if="!data.items.length" role="status">
            没有匹配的量表版本。请核对搜索词；正式等级须人工核实，不自动生成。
          </p>
          <table v-else>
            <caption class="sr-only">
              本运动项目的量表版本和维护入口
            </caption>
            <thead>
              <tr>
                <th scope="col">量表编码</th>
                <th scope="col">名称</th>
                <th scope="col">等级数</th>
                <th scope="col">状态</th>
                <th scope="col">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="s in data.items" :key="s.id">
                <td>{{ s.code }}</td>
                <td>{{ s.name }}</td>
                <td>{{ s.levelCount }}</td>
                <td>{{ s.enabled ? '已启用' : '已停用' }}</td>
                <td>
                  <ElButton
                    :disabled="busy || blocked || dirty"
                    :aria-label="`查看量表 ${s.code}`"
                    @click="editor.choose(s)"
                    >查看并维护</ElButton
                  >
                </td>
              </tr>
            </tbody>
          </table>
          <div class="catalog-pagination">
            <ElButton :disabled="busy || dirty || blocked || page <= 1" @click="read(page - 1)"
              >上一页</ElButton
            ><span>第{{ page }}页 · 共{{ data.total }}版</span
            ><ElButton
              :disabled="busy || dirty || blocked || page * 20 >= data.total"
              @click="read(page + 1)"
              >下一页</ElButton
            >
          </div>
        </section>
        <section
          class="form-card catalog-editor scale-editor"
          aria-labelledby="scale-editor-heading"
        >
          <div class="catalog-heading">
            <h2 id="scale-editor-heading">
              {{
                selected
                  ? selected.enabled
                    ? '停用此量表版本'
                    : '启用此量表版本'
                  : '创建新量表版本'
              }}
            </h2>
            <ElButton v-if="selected || dirty" :disabled="busy || blocked" @click="editor.cancel">{{
              dirty ? '放弃编辑' : '返回新建'
            }}</ElButton>
          </div>
          <p v-if="blocked" role="alert">
            本次操作不能再次提交。请重新读取并按原编码核对，不会自动重试或恢复旧成功回执。
          </p>
          <form @submit.prevent="editor.save">
            <fieldset :disabled="busy || blocked || loading">
              <legend class="sr-only">当前量表操作</legend>
              <template v-if="!selected">
                <label for="scale-code">量表稳定编码</label
                ><input
                  id="scale-code"
                  v-model="form.code"
                  maxlength="40"
                  autocomplete="off"
                  required
                  aria-describedby="scale-code-help"
                />
                <p id="scale-code-help">
                  编码为2～40位大写英文字母、数字或下划线，首位为字母；创建后不可修改或复用，停用也保留。
                </p>
                <label for="scale-name">量表名称</label
                ><input id="scale-name" v-model="form.name" maxlength="60" required />
                <ScaleDefinitionFields
                  :levels="form.levels"
                  @add="editor.add"
                  @remove="editor.remove"
                  @move="editor.move"
                />
              </template>
              <template v-else>
                <p>
                  已读取：{{ selected.name }}（{{ selected.code }}）；状态版本{{
                    selected.version
                  }}，当前{{ selected.enabled ? '已启用' : '已停用' }}。
                </p>
                <ol class="scale-saved-levels" aria-label="已保存的等级顺序">
                  <li v-for="l in selected.levels" :key="l.code">{{ l.code }} · {{ l.name }}</li>
                </ol>
                <p>
                  本次只{{
                    selected.enabled ? '停用' : '启用'
                  }}这一版。等级定义不可编辑，其他启用版本不会自动停用，旧资料不会自动转换。
                </p>
              </template>
              <label for="scale-reason">操作理由</label
              ><textarea
                id="scale-reason"
                v-model="form.reason"
                maxlength="400"
                rows="3"
                required
              />
              <p>1～400字，写入操作历史；不要填写私密信息。新建默认停用，需单独确认启用。</p>
              <label class="catalog-confirm" for="scale-confirm"
                ><input
                  id="scale-confirm"
                  v-model="confirmed"
                  type="checkbox"
                />我已核对所属项目、等级顺序及本次操作；提交后不自动重试</label
              >
              <ElButton type="primary" native-type="submit" :disabled="!canSave" :loading="busy"
                >保存量表操作</ElButton
              >
            </fieldset>
          </form>
        </section>
      </template>
    </ReadState>
  </section>
</template>
