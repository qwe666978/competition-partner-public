<script setup lang="ts">
import { reactive } from 'vue'
import { RouterLink, onBeforeRouteLeave } from 'vue-router'
import { ElButton } from 'element-plus'
import { venueConsentApi as api } from './api'
import { useSportEditor } from '../personal-sport/useSportEditor'
import ReadState from '../../competition/moderation/ReadState.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import '../personal-sport/personal-sport.css'
import './venue-consent.css'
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
  <div class="page-container account-page sport-settings-page venue-consent-page">
    <div class="page-title-row">
      <div>
        <h1>体育场地匹配授权</h1>
        <p>你决定私人可达场地是否可用于本人的体育岗位核对。</p>
      </div>
      <ElButton :disabled="editor.busy || editor.loading" @click="editor.requestRead"
        >重新读取体育场地授权</ElButton
      >
    </div>
    <FeedbackAlert
      :message="editor.saved ? '体育场地使用授权已保存，其他授权未改变。' : editor.feedback"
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
        aria-labelledby="venue-consent-title"
      >
        <h2 id="venue-consent-title">独立使用授权</h2>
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
                id="venue-consent-use"
                v-model="editor.choice"
                type="checkbox"
              />允许将本人可达场地用于体育匹配</label
            >
            <p>
              运动项目核对通过且本授权有效后，只读取团队指定城市下本人的可达资料，与已审场地要求比较；不读取其他城市或队友的私人选择。
            </p>
            <p>
              任一场地相交时该条件满足；明确该城市暂无可达场地或没有交集时不满足。未填、未授权或相关词典项停用时待确认；不显示地点细节或分数，也不自动申请、邀请或入队。
            </p>
            <label class="sport-check"
              ><input
                id="venue-consent-confirm"
                v-model="editor.confirmed"
                type="checkbox"
                :disabled="!editor.dirty"
              />确认保存本次体育场地使用授权</label
            >
          </fieldset>
          <ElButton
            type="primary"
            native-type="submit"
            :disabled="!editor.canSave"
            :loading="editor.busy"
            >保存体育场地授权</ElButton
          >
        </form>
        <p v-if="editor.blocked" role="status">
          请先重新读取服务器状态，不会自动重试。重读不等于取得上次保存的回执。
        </p>
        <p>
          关闭后保留私人可达场地，不改变运动项目、位置、水平、体育时间、通用匹配字段、发现、邀请或履历授权。变更影响后续新核对，已返回的内容或进行中的一致快照无法收回。
        </p>
      </section>
    </ReadState>
    <nav class="settings-actions" aria-label="体育场地授权相关入口">
      <RouterLink to="/account/sport-venues">编辑本人可达场地</RouterLink>
      <RouterLink to="/teams">普通招募浏览</RouterLink>
    </nav>
    <p>
      保存后返回原岗位，手动重新读取预览。这里只核对本人声明与团队已审要求，不推断住址、距离或实际交通保证；场地条件相符仍需核对其他体育条件和官方资格。场地适配度只反映双方的已选范围，不代表成功率。
    </p>
  </div>
</template>
