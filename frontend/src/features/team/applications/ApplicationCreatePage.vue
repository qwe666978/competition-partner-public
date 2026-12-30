<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { applicationApi, type Receipt } from './api'
import { publicRecruitmentApi } from '../public/api'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { ApiError, errorMessage } from '../../../api/http'
import { actionKeys, formatTime } from '../../competition/moderation/actionKeys'
import '../public/public.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const read = usePageRead(() => publicRecruitmentApi.detail(id.value), {
  private: true,
  key: () => id.value,
})
const { session, data, loading, error, status, capture, current, retry } = read
const position = ref(''),
  message = ref(''),
  acknowledged = ref(false),
  busy = ref(false),
  feedback = ref(''),
  blocked = ref(false),
  receipt = ref<Receipt | null>(null),
  keys = actionKeys()
watch([id, () => session.user?.id, () => session.authGeneration], () => {
  position.value = ''
  message.value = ''
  acknowledged.value = false
  busy.value = false
  feedback.value = ''
  blocked.value = false
  receipt.value = null
  keys.clear()
})
watch(
  () => data.value?.team.recruitmentVersion,
  () => {
    acknowledged.value = false
    if (!data.value?.positions.some((p) => p.code === position.value)) position.value = ''
  },
)
async function reload() {
  if (busy.value) return
  const snapshot = capture()
  await read.reload()
  if (current(snapshot)) {
    acknowledged.value = false
    blocked.value = false
  }
}
async function submit() {
  if (
    !data.value ||
    loading.value ||
    error.value ||
    !position.value ||
    !message.value.trim() ||
    !acknowledged.value ||
    busy.value ||
    blocked.value ||
    receipt.value
  )
    return
  const snapshot = capture(),
    body = {
      expectedRecruitmentVersion: data.value.team.recruitmentVersion,
      positionCode: position.value,
      message: message.value.trim(),
      eligibilityAcknowledged: true,
    }
  busy.value = true
  feedback.value = ''
  try {
    const result = await applicationApi.submit(
      id.value,
      body,
      keys.forRequest('apply', id.value, body),
    )
    if (current(snapshot)) receipt.value = result
  } catch (cause) {
    if (current(snapshot)) {
      feedback.value = errorMessage(cause)
      blocked.value = cause instanceof ApiError && [401, 403, 404, 409].includes(cause.status)
    }
  } finally {
    if (current(snapshot)) busy.value = false
  }
}
</script>
<template>
  <div class="page-container account-page moderation-page public-recruitment-page">
    <div class="breadcrumb">
      <RouterLink :to="`/teams/${id}`">招募详情</RouterLink><span>/</span><span>申请加入</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>申请加入</h1>
        <p>提交意向不占席位，也不表示已入队或完成官方报名。</p>
      </div>
      <ElButton :disabled="busy || loading" @click="reload">重新核对招募</ElButton>
    </div>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="retry"
    >
      <section v-if="receipt" class="form-card" role="status">
        <h2>申请已记录</h2>
        <p>等待当前队长处理；批准入队时仍需重新校验席位、资格和招募状态。申请本身不占席位。</p>
        <RouterLink :to="`/account/team-applications/${receipt.id}`" class="button-link primary"
          >查看本人申请</RouterLink
        >
      </section>
      <section v-else-if="data" class="form-card">
        <h2>{{ data.team.name }}</h2>
        <p>申请理由及后续撤回原因会向本队当前队长展示，请勿填写私密联系方式或证明材料。</p>
        <p>
          站内人数 {{ data.team.memberCount }}/{{ data.team.capacity }}（含队长） · 截止
          {{ formatTime(data.team.recruitmentDeadline) }}
        </p>
        <RouterLink :to="`/competitions/${data.team.scopeId}`" class="text-link"
          >查看赛事资格与官方入口</RouterLink
        >
        <FeedbackAlert :message="feedback" />
        <p v-if="blocked" role="status">
          请重新核对招募和请求记录后再操作；会话失效时请重新登录。<RouterLink to="/login"
            >去登录</RouterLink
          >
          · <RouterLink to="/account/team-applications">查看本人申请记录</RouterLink>
        </p>
        <form @submit.prevent="submit">
          <fieldset :disabled="busy || blocked" class="application-fields">
            <label for="application-position">申请岗位</label
            ><select id="application-position" v-model="position" required>
              <option value="" disabled>请选择岗位</option>
              <option v-for="p in data.positions" :key="p.code" :value="p.code">
                {{ p.title }}（目标 {{ p.targetCount }} 人）
              </option>
            </select>
            <template v-for="p in data.positions.filter((p) => p.code === position)" :key="p.code"
              ><p class="public-recruitment-text">{{ p.requirementsText || '未补充岗位说明' }}</p>
              <ul>
                <li v-for="s in p.skills" :key="s.skillId">
                  {{ s.name }} · 等级 {{ s.requiredLevel }}/5 ·
                  {{ s.hardRequired ? '硬要求（自评声明）' : '偏好' }}
                </li>
              </ul></template
            >
            <label for="application-message">申请理由</label
            ><textarea
              id="application-message"
              v-model="message"
              required
              maxlength="800"
              rows="5"
              placeholder="说明希望承担的工作和合作安排，请勿填写私密联系方式。"
            />
            <label
              ><input
                v-model="acknowledged"
                type="checkbox"
                required
              />我已阅读官方资格和本岗位要求；最终资格须本人向主办方确认。</label
            >
            <ElButton
              native-type="submit"
              type="primary"
              :loading="busy"
              :disabled="!position || !message.trim() || !acknowledged || blocked"
              >提交申请意向</ElButton
            >
          </fieldset>
        </form>
      </section>
    </ReadState>
  </div>
</template>
<style scoped>
.application-fields {
  border: 0;
  padding: 0;
  margin: 24px 0 0;
  display: grid;
  gap: 16px;
}
select,
textarea {
  width: 100%;
  box-sizing: border-box;
  padding: 12px;
  border: 1px solid var(--line);
  border-radius: 8px;
  font: inherit;
  color: inherit;
  background: var(--surface, white);
}
</style>
