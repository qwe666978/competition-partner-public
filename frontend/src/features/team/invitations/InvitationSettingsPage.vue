<script setup lang="ts">
import { useSettingsLeave } from '../../user/useSettingsLeave'
import { ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { ElButton } from 'element-plus'
import { invitationApi } from './api'
import { useInvitationPage } from './useInvitationPage'
import ReadState from '../../competition/moderation/ReadState.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import '../team.css'
const {
  session,
  data,
  loading,
  error,
  status,
  retry,
  refresh,
  write,
  busy,
  saved,
  feedback,
  actionStatus,
  disabled,
  blocked,
} = useInvitationPage(invitationApi.settings)
const enabled = ref(false),
  confirmed = ref(false)
watch([data, () => session.user?.id, () => session.authGeneration], () => {
  enabled.value = data.value?.enabled ?? false
  confirmed.value = false
})
watch([enabled, blocked], () => {
  confirmed.value = false
})
useSettingsLeave(
  () => busy.value,
  () => !!data.value && !saved.value && enabled.value !== data.value.enabled,
)
async function save() {
  if (!data.value || !confirmed.value || enabled.value === data.value.enabled || disabled.value)
    return
  const body = { expectedVersion: data.value.version, enabled: enabled.value }
  await write('invitation-settings', 'me', body, () => invitationApi.saveSettings(body))
}
</script>
<template>
  <div class="page-container account-page moderation-page invitation-page">
    <div class="page-title-row">
      <div>
        <h1>邀请接收设置</h1>
        <p>默认关闭，与履历公开、候选发现分别管理；当前仅成年人可开启。</p>
      </div>
      <ElButton :disabled="busy || loading" @click="refresh">重新读取设置</ElButton>
    </div>
    <FeedbackAlert
      :message="feedback"
      :type="saved ? (error ? 'warning' : 'success') : 'error'"
    /><ReadState
      :loading="loading || session.loading"
      :error="actionStatus ? feedback : error || session.error"
      :status="actionStatus || status"
      :login="!session.user && !session.error"
      @retry="session.user ? refresh() : retry()"
      ><section v-if="data" class="form-card membership-content">
        <h2>当前：{{ data.enabled ? '允许接收组队邀请' : '不接收新邀请' }}</h2>
        <p>
          本人用户编号：{{
            session.user?.id
          }}。如需受邀，请自行将编号提供给已知队长。这里没有公开搜索或联系方式展示。
        </p>
        <p>
          关闭只阻止新邀请，已收到的邀请仍可自行接受或拒绝；拉黑和资格规则仍生效。开启不公开你的履历、学校或联系方式。
        </p>
        <form class="team-form" @submit.prevent="save">
          <fieldset :disabled="disabled">
            <legend>接收偏好</legend>
            <label><input v-model="enabled" type="checkbox" />允许队长向我发送组队邀请</label
            ><label><input v-model="confirmed" type="checkbox" />确认保存本次邀请设置</label
            ><ElButton
              type="primary"
              native-type="submit"
              :disabled="disabled || !confirmed || enabled === data.enabled"
              >保存邀请设置</ElButton
            >
          </fieldset>
        </form>
        <p v-if="blocked">设置或权限已变化，请成功重新读取后再次选择并确认。</p>
        <RouterLink to="/account/team-invitations">查看我的组队邀请</RouterLink>
        <p>
          <RouterLink to="/account/discovery-settings" class="text-link"
            >单独管理被发现设置</RouterLink
          >
        </p>
      </section></ReadState
    >
  </div>
</template>
