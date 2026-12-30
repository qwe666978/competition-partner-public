<script setup lang="ts">
import { RouterLink, onBeforeRouteLeave, onBeforeRouteUpdate } from 'vue-router'
import { onMounted, onBeforeUnmount } from 'vue'
import { ElButton } from 'element-plus'
import ReadState from '../../competition/moderation/ReadState.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { useTeamRegionEditor } from './useTeamRegionEditor'
import '../team.css'
import '../game/team-game.css'
const {
  id,
  session,
  data,
  loading,
  error,
  status,
  retry,
  mode,
  regionId,
  confirmed,
  busy,
  saved,
  feedback,
  discard,
  uncertain,
  page,
  search,
  catalog,
  catalogData,
  catalogLoading,
  catalogError,
  catalogStatus,
  selected,
  gamesDomain,
  coherent,
  ready,
  dirty,
  valid,
  disabled,
  chooseMode,
  chooseRegion,
  find,
  readCurrent,
  requestReload,
  save,
} = useTeamRegionEditor()
const leave = () =>
  !busy.value &&
  (!(dirty.value || uncertain.value) ||
    globalThis.window.confirm('有未保存的区服选择或未确认请求，确认放弃并离开？'))
onBeforeRouteLeave(leave)
onBeforeRouteUpdate(leave)
function unload(e: globalThis.BeforeUnloadEvent) {
  if (dirty.value || uncertain.value || busy.value) {
    e.preventDefault()
    e.returnValue = ''
  }
}
onMounted(() => globalThis.window.addEventListener('beforeunload', unload))
onBeforeUnmount(() => globalThis.window.removeEventListener('beforeunload', unload))
</script>
<template>
  <div class="page-container account-page">
    <div class="breadcrumb">
      <RouterLink :to="`/account/teams/${id}`">团队详情</RouterLink><span>/</span
      ><span>团队区服要求</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>团队区服要求</h1>
        <p>当前队长选择本队招募区服，保存到私有工作稿。</p>
      </div>
      <ElButton :disabled="busy || loading" @click="requestReload">重新读取团队区服要求</ElButton>
    </div>
    <FeedbackAlert
      :message="feedback"
      :type="
        feedback.startsWith('团队区服要求已保存') || feedback.startsWith('原请求回执已恢复')
          ? 'success'
          : saved
            ? 'warning'
            : 'error'
      "
    />
    <section v-if="discard" class="form-card team-content" role="alert">
      <p>重新读取会放弃本页未保存选择和未确认请求，是否继续？</p>
      <ElButton :disabled="busy" @click="readCurrent">确认放弃并重新读取</ElButton
      ><ElButton @click="discard = false">保留本页选择</ElButton>
    </section>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.user ? requestReload() : retry()"
    >
      <section v-if="data" class="form-card team-content game-settings-section">
        <h2>{{ data.team.name }}</h2>
        <p>读取时团队版本 {{ data.draft.teamVersion }} · {{ data.draft.reviewStatus }}</p>
        <p>
          与招募正文、岗位及时间共用团队版本。保存不会公开或自动送审，也不会暂停旧已审招募；提交复审时才暂停。
        </p>
        <p v-if="!coherent" role="alert">两次读取的团队版本或状态不一致，请重新读取后再编辑。</p>
        <p v-else-if="!ready" role="status">
          当前团队、来源、截止或审核状态不支持此保存；待审须先撤回，已审须先明确开启招募修订。{{
            data.sourceError
          }}
        </p>
        <p v-if="!gamesDomain" role="status">
          仅电竞领域可指定区服；若保留了过时声明，可明确选择未填写清空。
        </p>
        <p>
          已保存区服：{{ data.draft.gameRegionRequirement.region?.name ?? '未填写'
          }}<span v-if="data.draft.gameRegionRequirement.region?.enabled === false"
            >（当前已停用）</span
          >
        </p>
        <p>须先选择启用的团队游戏平台；修改平台前必须明确清空区服要求，不自动换绑。</p>
        <RouterLink :to="`/account/teams/${id}/game-platform`">核对团队平台要求</RouterLink> ·
        <RouterLink :to="`/account/teams/${id}/game-jobs`">岗位位置与段位</RouterLink>
        <form class="team-form" @submit.prevent="save(false)">
          <fieldset :disabled="disabled">
            <legend>本次区服声明</legend>
            <label for="team-region-mode">声明方式</label
            ><select id="team-region-mode" :value="mode" @change="chooseMode">
              <option value="UNKNOWN">未填写</option>
              <option value="SELECTED" :disabled="!gamesDomain">指定一个区服</option>
            </select>
            <div v-if="mode === 'SELECTED'" class="game-catalog">
              <p v-if="selected?.enabled === false" role="alert">
                所选区服当前已停用，请改选启用区服或清空声明。
              </p>
              <div class="game-search">
                <label for="team-region-search">查找启用区服</label
                ><input
                  id="team-region-search"
                  v-model="search"
                  maxlength="60"
                  @keydown.enter.prevent="find"
                /><ElButton :disabled="catalogLoading" @click="find">查找区服</ElButton>
              </div>
              <ReadState
                :loading="catalogLoading"
                :error="catalogError"
                :status="catalogStatus"
                @retry="catalog.reload"
              >
                <template v-if="catalogData"
                  ><label for="team-region-id">区服要求</label
                  ><select id="team-region-id" :value="regionId ?? ''" @change="chooseRegion">
                    <option value="">请选择区服</option>
                    <option
                      v-if="selected && !catalogData.items.some((s) => s.id === selected?.id)"
                      :value="selected.id"
                      :disabled="!selected.enabled"
                    >
                      {{ selected.name }}{{ selected.enabled ? '（已选）' : '（已停用）' }}
                    </option>
                    <option v-for="s in catalogData.items" :key="s.id" :value="s.id">
                      {{ s.name }}
                    </option>
                  </select>
                  <p v-if="!catalogData.items.length" role="status">
                    没有可选择的启用区服，可调整搜索或保存未填写；不会自动指定。
                  </p>
                  <div class="game-pagination">
                    <ElButton :disabled="page <= 1 || catalogLoading" @click="page--"
                      >上一页区服</ElButton
                    ><span>第 {{ page }} 页</span
                    ><ElButton
                      :disabled="page * 20 >= catalogData.total || catalogLoading"
                      @click="page++"
                      >下一页区服</ElButton
                    >
                  </div></template
                >
              </ReadState>
            </div>
            <p v-if="dirty" role="status">本页有未保存的区服声明。</p>
            <label class="game-check"
              ><input
                id="team-region-confirm"
                v-model="confirmed"
                type="checkbox"
                :disabled="!dirty || !valid"
              />确认保存本次团队区服要求</label
            >
          </fieldset>
          <ElButton
            type="primary"
            native-type="submit"
            :disabled="disabled || !confirmed || !dirty || !valid"
            :loading="busy"
            >保存团队区服要求</ElButton
          >
        </form>
        <div v-if="uncertain" role="alert">
          <p>原请求已固定，恢复回执不会恢复旧内容或覆盖当前新状态。</p>
          <ElButton :disabled="busy || loading" @click="save(true)">恢复原请求回执</ElButton>
        </div>
        <p>
          仅声明团队区服要求，不读取个人区服意愿，不自动入队，不证明区服互通或其他电竞条件满足。审核快照保留提交时名称；当前启用状态由服务端复核。
        </p>
      </section>
    </ReadState>
  </div>
</template>
