<script setup lang="ts">
import { reactive } from 'vue'
import { RouterLink, onBeforeRouteLeave } from 'vue-router'
import { ElButton } from 'element-plus'
import { gamePlatformConsentApi as api } from './api'
import { useSportEditor } from '../personal-sport/useSportEditor'
import ReadState from '../../competition/moderation/ReadState.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import '../personal-sport/personal-sport.css'
import './game-platform-consent.css'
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
  <div class="page-container account-page sport-settings-page game-platform-consent-page">
    <div class="page-title-row">
      <div>
        <h1>游戏平台意愿匹配授权</h1>
        <p>你决定私人游戏平台意愿是否可用于本人的岗位核对。</p>
      </div>
      <ElButton :disabled="editor.busy || editor.loading" @click="editor.requestRead"
        >重新读取平台授权</ElButton
      >
    </div>
    <FeedbackAlert
      :message="editor.saved ? '游戏平台意愿使用授权已保存，其他授权未改变。' : editor.feedback"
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
        aria-labelledby="game-platform-consent-title"
      >
        <h2 id="game-platform-consent-title">独立使用授权</h2>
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
                id="game-platform-consent-use"
                v-model="editor.choice"
                type="checkbox"
              />允许将本人游戏平台意愿用于匹配</label
            >
            <p>
              先核对游戏条件，通过后才核对已审团队平台。未填写、未授权或相关游戏/平台停用时待确认；明确该游戏暂无愿意使用的平台时不满足，有效选择包含团队指定平台时该项相符。
            </p>
            <p>
              不向队长或其他人展示私人平台选择，不推断设备、账号资格或跨平台互通，不证明游戏水平或参赛资格，也不自动申请、邀请或入队。参与电竞推荐需另行授权。推荐分数只表示合作适配度，不代表成功率。
            </p>
            <label class="sport-check"
              ><input
                id="game-platform-consent-confirm"
                v-model="editor.confirmed"
                type="checkbox"
                :disabled="!editor.dirty"
              />确认保存本次游戏平台意愿使用授权</label
            >
          </fieldset>
          <ElButton
            type="primary"
            native-type="submit"
            :disabled="!editor.canSave"
            :loading="editor.busy"
            >保存平台授权</ElButton
          >
        </form>
        <p v-if="editor.blocked" role="status">
          请先重新读取服务器状态，不会自动重试。重读不等于取得上次保存的回执。
        </p>
        <p>
          关闭后保留私人填写，不改变游戏意愿、运动项目、技能、时间、发现、邀请或履历授权。变更影响后续新核对，已返回的内容或进行中的一致快照无法收回。
        </p>
      </section>
    </ReadState>
    <nav class="settings-actions" aria-label="平台授权相关入口">
      <RouterLink to="/account/game-platforms">编辑私人平台意愿</RouterLink>
      <RouterLink to="/teams">普通招募浏览</RouterLink>
    </nav>
    <p>
      保存后返回原岗位，手动重新读取预览。平台相符仍需确认其他电竞条件和官方资格；单项相符不代表完整适配或官方报名成功。
    </p>
  </div>
</template>
