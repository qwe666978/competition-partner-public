<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { ElButton } from 'element-plus'
import { useSessionStore } from '../../stores/session'
import { ApiError, errorMessage } from '../../api/http'
import FeedbackAlert from '../../components/FeedbackAlert.vue'
import ReadState from '../competition/moderation/ReadState.vue'
import { actionKeys } from '../competition/moderation/actionKeys'
import { experienceApi } from './api'
import { emptyInput, normalized, issues, type ExperienceInput, type Experience } from './model'
import ExperienceFields from './ExperienceFields.vue'
import './resume.css'
const session = useSessionStore(),
  form = reactive(emptyInput()),
  confirmed = ref(false),
  busy = ref(false),
  blocked = ref(false),
  feedback = ref(''),
  status = ref(0),
  saved = ref<Experience | null>(null),
  uncertain = ref<ExperienceInput | null>(null),
  keys = actionKeys()
let generation = 0
const errors = computed(() => issues(form)),
  disabled = computed(() => busy.value || blocked.value || !!saved.value || !!uncertain.value)
function reset() {
  generation++
  Object.assign(form, emptyInput())
  confirmed.value = busy.value = blocked.value = false
  feedback.value = ''
  status.value = 0
  saved.value = uncertain.value = null
  keys.clear()
}
watch([() => session.user?.id, () => session.authGeneration], reset, { flush: 'sync' })
watch(form, () => (confirmed.value = false), { flush: 'sync' })
onBeforeUnmount(reset)
async function save(replay = false) {
  if (
    !session.user ||
    busy.value ||
    blocked.value ||
    saved.value ||
    (replay ? !uncertain.value : !!uncertain.value || !confirmed.value || errors.value.length)
  )
    return
  const body = uncertain.value ?? normalized(form),
    token = generation,
    user = session.user.id,
    auth = session.authGeneration
  const current = () =>
    token === generation && session.user?.id === user && session.authGeneration === auth
  busy.value = true
  feedback.value = ''
  status.value = 0
  try {
    const result = await experienceApi.create(
      body,
      keys.forRequest('experience-create', 'self', body),
    )
    if (current()) {
      saved.value = result
      uncertain.value = null
      confirmed.value = false
      feedback.value = '私有经历已保存。仅自己可见。'
    }
  } catch (cause) {
    if (!current()) return
    feedback.value = errorMessage(cause)
    confirmed.value = false
    const code = cause instanceof ApiError ? cause.status : 0
    if ([401, 403, 404].includes(code)) {
      status.value = code
      Object.assign(form, emptyInput())
      uncertain.value = null
      keys.clear()
      blocked.value = true
    } else if (code === 0 || code >= 500) {
      uncertain.value = { ...body }
      feedback.value += ' 保存结果尚未确认；仅可重试原请求，不会自动重新创建。'
    } else if (code === 409) {
      blocked.value = true
      feedback.value += ' 请保留原操作并核对我的私有经历，避免重复创建。'
    }
  } finally {
    if (current()) busy.value = false
  }
}
</script>
<template>
  <div class="page-container account-page resume-page">
    <div class="breadcrumb">
      <RouterLink to="/account/experiences">我的私有经历</RouterLink><span>/</span
      ><span>新增私有经历</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>新增私有经历</h1>
        <p>先记录自己的经历，全部内容仅自己可见。</p>
      </div>
    </div>
    <ReadState
      :loading="session.loading"
      :error="session.error || ([401, 403, 404].includes(status) ? feedback : '')"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.restoreSession()"
    >
      <section class="form-card resume-content">
        <p>
          用户自述不等于官方认证。保存后可继续修改并保留旧版本，暂不支持删除，请先核对；勿填联系方式或其他人的私人信息。
        </p>
        <FeedbackAlert :message="feedback" :type="saved ? 'success' : 'error'" />
        <template v-if="saved"
          ><RouterLink :to="`/account/experiences/${saved.id}`" class="button-link primary"
            >查看已保存经历</RouterLink
          ><RouterLink to="/account/experiences" class="resume-back text-link"
            >返回经历列表</RouterLink
          ></template
        >
        <form v-else class="resume-form" @submit.prevent="save()">
          <fieldset :disabled="disabled">
            <ExperienceFields
              :model-value="form"
              @update:model-value="Object.assign(form, $event)"
            />
            <ul v-if="form.title && errors.length" role="alert">
              <li v-for="e in errors" :key="e">{{ e }}</li>
            </ul>
            <label class="resume-confirm"
              ><input
                v-model="confirmed"
                type="checkbox"
                :disabled="!!errors.length"
              />确认内容无误，保存为私有经历</label
            ><ElButton
              type="primary"
              native-type="submit"
              :loading="busy"
              :disabled="!confirmed || !!errors.length || disabled"
              >保存私有经历</ElButton
            >
          </fieldset>
        </form>
        <div v-if="uncertain">
          <p>原请求已冻结。重试使用相同操作键，不会因重复点击新增记录。</p>
          <ElButton :disabled="busy" @click="save(true)">重试原保存</ElButton
          ><RouterLink to="/account/experiences" class="resume-back text-link"
            >查看列表核对</RouterLink
          >
        </div>
      </section>
    </ReadState>
  </div>
</template>
