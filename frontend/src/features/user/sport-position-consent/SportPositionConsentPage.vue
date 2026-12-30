<script setup lang="ts">
import { reactive } from 'vue'
import { RouterLink, onBeforeRouteLeave } from 'vue-router'
import { ElButton } from 'element-plus'
import { positionConsentApi as api } from './api'
import { useSportEditor } from '../personal-sport/useSportEditor'
import ReadState from '../../competition/moderation/ReadState.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import '../personal-sport/personal-sport.css'
import './position-consent.css'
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
  <div class="page-container account-page sport-settings-page position-consent-page">
    <div class="page-title-row">
      <div>
        <h1>位置匹配授权</h1>
        <p>你决定私人运动位置意愿是否可用于本人的岗位核对。</p>
      </div>
      <ElButton :disabled="editor.busy || editor.loading" @click="editor.requestRead"
        >重新读取位置授权</ElButton
      >
    </div>
    <FeedbackAlert :message="editor.feedback" :type="editor.saved ? 'success' : 'warning'" />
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
        aria-labelledby="position-consent-title"
      >
        <h2 id="position-consent-title">独立使用授权</h2>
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
                id="position-consent-use"
                v-model="editor.choice"
                type="checkbox"
              />允许将本人运动位置意愿用于匹配</label
            >
            <p>
              仅用于本人查看已审岗位的必需位置条件。不限位置不读私人位置；指定必需位置还需运动项目核对通过。未知或未授权不会被当作满足。
            </p>
            <p>
              这不公开位置，不证明能力或参赛资格，也不自动申请、邀请或入队；位置适配可参与授权范围内的推荐，分数不代表成功率。
            </p>
            <label class="sport-check"
              ><input
                id="position-consent-confirm"
                v-model="editor.confirmed"
                type="checkbox"
                :disabled="!editor.dirty"
              />确认保存本次位置使用授权</label
            >
          </fieldset>
          <ElButton
            type="primary"
            native-type="submit"
            :disabled="!editor.canSave"
            :loading="editor.busy"
            >保存位置授权</ElButton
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
    <nav class="settings-actions" aria-label="位置授权相关入口">
      <RouterLink to="/account/sport-positions">编辑私人运动位置</RouterLink>
      <RouterLink to="/teams">普通招募浏览</RouterLink>
    </nav>
    <p>保存后返回原岗位，手动重新读取预览。位置条件相符仍需核对水平、场地、共同时间和官方资格。</p>
  </div>
</template>
