<script setup lang="ts">
import { reactive } from 'vue'
import { RouterLink, onBeforeRouteLeave } from 'vue-router'
import { ElButton } from 'element-plus'
import { levelConsentApi as api } from './api'
import { useSportEditor } from '../personal-sport/useSportEditor'
import ReadState from '../../competition/moderation/ReadState.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import '../personal-sport/personal-sport.css'
import './level-consent.css'
const editor = reactive(
  useSportEditor(
    api.read,
    (p) => p.useForMatching,
    api.save,
    (a, b) => a === b,
    (v) => typeof v === 'boolean',
  ),
)
onBeforeRouteLeave(
  () =>
    !editor.busy &&
    (!(editor.dirty || editor.blocked) ||
      globalThis.window.confirm('授权选择尚未保存或结果尚未核对。确认放弃本页并离开？')),
)
</script>
<template>
  <div class="page-container account-page sport-settings-page level-consent-page">
    <div class="page-title-row">
      <div>
        <h1>水平匹配授权</h1>
        <p>你决定私人自评运动水平是否可用于本人的岗位核对。</p>
      </div>
      <ElButton :disabled="editor.busy || editor.loading" @click="editor.requestRead"
        >重新读取水平授权</ElButton
      >
    </div>
    <FeedbackAlert
      :message="editor.saved ? '水平使用授权已保存，其他授权未改变。' : editor.feedback"
      :type="editor.saved ? 'success' : 'warning'"
    />
    <section v-if="editor.discard" class="form-card" role="alert">
      <p>重读会放弃本页未保存选择，是否继续？</p>
      <ElButton @click="editor.reload">确认放弃并重新读取授权</ElButton
      ><ElButton @click="editor.discard = false">保留本页选择</ElButton>
    </section>
    <ReadState
      :loading="editor.loading || editor.session.loading"
      :error="editor.error || editor.session.error"
      :status="editor.status"
      :login="!editor.session.user && !editor.session.error"
      @retry="editor.requestRead"
    >
      <section
        v-if="editor.data"
        class="form-card sport-settings-section"
        aria-labelledby="level-consent-title"
      >
        <h2 id="level-consent-title">独立使用授权</h2>
        <p>
          服务器已保存：{{ editor.data.useForMatching ? '允许使用' : '不允许使用' }} · 授权版本
          {{ editor.data.version }}
        </p>
        <p>默认关闭。仅当前有效成年账号可开启，其他年龄只可关闭；服务端会再次校验。</p>
        <form @submit.prevent="editor.save">
          <fieldset :disabled="editor.disabled">
            <legend>本次授权选择</legend>
            <label class="sport-check"
              ><input
                id="level-consent-use"
                v-model="editor.choice"
                type="checkbox"
              />允许将本人自评运动水平用于匹配</label
            >
            <p>
              仅用于本人查看已审岗位的必需水平条件。不限水平和非必需区间不读取私人等级；必需区间还需运动项目核对通过，并使用同一量表。未知或未授权不会被当作满足。
            </p>
            <p>
              不同量表版本不自动换算；这不公开等级，不证明能力或参赛资格，也不自动申请、邀请或入队；同一量表内的水平适配可参与推荐，分数不代表成功率。
            </p>
            <label class="sport-check"
              ><input
                id="level-consent-confirm"
                v-model="editor.confirmed"
                type="checkbox"
                :disabled="!editor.dirty"
              />确认保存本次水平使用授权</label
            >
          </fieldset>
          <ElButton
            type="primary"
            native-type="submit"
            :disabled="!editor.canSave"
            :loading="editor.busy"
            >保存水平授权</ElButton
          >
        </form>
        <p v-if="editor.blocked" role="status">
          请先重新读取服务器状态，不会自动重试。重读不等于取得上次保存的回执。
        </p>
        <p>
          关闭后保留私人填写，不改变运动项目、技能、时间、发现、邀请或履历授权。变更影响后续新核对，已返回的内容或进行中的一致快照无法收回。
        </p>
      </section>
    </ReadState>
    <nav class="settings-actions" aria-label="水平授权相关入口">
      <RouterLink to="/account/sport-levels">编辑私人运动水平</RouterLink>
      <RouterLink to="/teams">普通招募浏览</RouterLink>
    </nav>
    <p>
      保存后返回原岗位，手动重新读取预览。水平条件相符仍需核对场地、共同时间、其他体育条件和官方资格。
    </p>
  </div>
</template>
