<script setup lang="ts">
import { useSettingsLeave } from '../useSettingsLeave'
import { computed, ref, watch } from 'vue'
import { ElButton } from 'element-plus'
import { personalLocationApi } from './api'
import {
  modeLabels,
  modeHelp,
  isChoice,
  canSubmit,
  toChoice,
  updateBody,
  type LocationChoice,
} from './model'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import { ApiError, errorMessage } from '../../../api/http'
import '../personal-cooperation/personal-cooperation.css'
import CityPicker from '../../team/position-location/CityPicker.vue'
const { session, data, loading, error, status, reload, retry, capture, current } = usePageRead(
  () => personalLocationApi.read(),
  { private: true },
)
const choice = ref<LocationChoice | null>(null),
  confirmed = ref(false),
  busy = ref(false),
  blocked = ref(false),
  uncertain = ref(false),
  discard = ref(false),
  feedback = ref(''),
  saved = ref(false)
const dirty = computed(
  () =>
    !!data.value &&
    !!choice.value &&
    JSON.stringify(choice.value) !== JSON.stringify(toChoice(data.value)),
)
useSettingsLeave(
  () => busy.value,
  () => dirty.value || uncertain.value,
)
const inconsistent = computed(() => !!choice.value?.displaySummary && !choice.value.useForMatching)
const disabled = computed(
  () =>
    busy.value ||
    loading.value ||
    session.loading ||
    !!session.error ||
    blocked.value ||
    !!error.value ||
    !session.user,
)
const canSave = computed(
  () =>
    !!data.value &&
    data.value.version < Number.MAX_SAFE_INTEGER &&
    !!choice.value &&
    isChoice(choice.value) &&
    canSubmit(data.value, choice.value) &&
    dirty.value &&
    confirmed.value &&
    !disabled.value,
)
function clearPrivate() {
  data.value = null
  choice.value = null
  confirmed.value = false
  uncertain.value = false
}
watch(
  [() => session.user?.id, () => session.authGeneration],
  () => {
    clearPrivate()
    busy.value = blocked.value = discard.value = saved.value = false
    feedback.value = ''
  },
  { flush: 'sync' },
)
watch(data, (p) => {
  if (p) {
    choice.value = toChoice(p)
    confirmed.value = false
  }
})
watch(
  choice,
  () => {
    confirmed.value = false
  },
  { deep: true, flush: 'sync' },
)
watch(status, (code) => {
  if ([401, 403, 404].includes(code)) clearPrivate()
})
function edited() {
  saved.value = false
  feedback.value = ''
}
async function readCurrent() {
  if (busy.value) return
  const snapshot = capture(),
    unknown = uncertain.value
  discard.value = false
  feedback.value = ''
  saved.value = false
  confirmed.value = false
  await reload()
  if (!current(snapshot)) return
  if (!error.value) {
    if (data.value) choice.value = toChoice(data.value)
    blocked.value = false
    uncertain.value = false
    if (unknown)
      feedback.value = '已读取服务器状态。请核对当前内容，重新读取不等于已取得上次保存回执。'
  }
}
function requestRead() {
  if (dirty.value || uncertain.value) discard.value = true
  else void readCurrent()
}
async function save() {
  if (!canSave.value || !data.value || !choice.value) return
  const body = updateBody(data.value.version, choice.value),
    snapshot = capture()
  busy.value = true
  feedback.value = ''
  saved.value = false
  try {
    const result = await personalLocationApi.save(body)
    if (!current(snapshot)) return
    data.value = result
    confirmed.value = false
    saved.value = true
    feedback.value = '个人接受城市与授权已保存。发现、邀请接收、原四类授权和履历设置未改变。'
  } catch (cause) {
    if (!current(snapshot)) return
    confirmed.value = false
    feedback.value = errorMessage(cause)
    const code = cause instanceof ApiError ? cause.status : 0
    if (
      code === 400 ||
      (code === 403 && cause instanceof ApiError && cause.details.code === 'AGE_FLOW_UNAVAILABLE')
    ) {
      feedback.value += ' 本次保存被拒绝，已保留选择；请调整后重新确认。'
    } else if ([401, 403, 404].includes(code)) {
      status.value = code
      error.value = feedback.value
      clearPrivate()
    } else {
      blocked.value = true
      if (code === 409) feedback.value += ' 本页选择已保留，尚未保存。请读取服务器状态后重新选择。'
      else if (code === 429) feedback.value += ' 本次保存被限流，请稍后读取服务器状态。'
      else {
        uncertain.value = true
        feedback.value += ' 保存结果尚未确认。请读取服务器状态核对，不会自动重试保存。'
      }
    }
  } finally {
    if (current(snapshot)) busy.value = false
  }
}
</script>
<template>
  <div class="page-container account-page personal-cooperation-page">
    <div class="page-title-row">
      <div>
        <h1>个人接受城市</h1>
        <p>填写可接受的合作城市，分别决定是否允许匹配使用和摘要展示。</p>
      </div>
      <ElButton :disabled="busy || loading" @click="requestRead">读取服务器状态</ElButton>
    </div>
    <FeedbackAlert :message="feedback" :type="saved ? 'success' : 'error'" />
    <section v-if="discard" class="form-card" role="alert">
      <p>重新读取会放弃本页未保存的选择，是否继续？</p>
      <ElButton :disabled="busy" @click="readCurrent">确认放弃并重新读取</ElButton
      ><ElButton @click="discard = false">保留本页选择</ElButton>
    </section>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.user ? requestRead() : retry()"
    >
      <form
        v-if="data && choice"
        class="form-card personal-cooperation-form"
        @submit.prevent="save"
      >
        <h2>已保存选择：{{ modeLabels[data.mode] }}</h2>
        <p>
          匹配使用：{{ data.useForMatching ? '允许' : '不允许' }} · 摘要展示：{{
            data.displaySummary ? '允许' : '不允许'
          }}
        </p>
        <ul v-if="data.cities.length">
          <li v-for="city in data.cities" :key="city.id">
            已保存：{{ city.regionName }} · {{ city.cityName
            }}<strong v-if="data.unavailableCityIds.includes(city.id)">（已停用）</strong>
          </li>
        </ul>
        <p class="personal-cooperation-note">
          私人填写与授权分别管理，两个授权默认关闭。关闭授权后保留你的填写；修改本页需保存才生效。
        </p>
        <fieldset :disabled="disabled" @change="edited">
          <legend>本页选择</legend>
          <label for="personal-location-mode" class="personal-cooperation-label"
            >可接受的合作城市<select
              id="personal-location-mode"
              v-model="choice.mode"
              aria-describedby="personal-location-mode-help"
            >
              <option v-for="(label, mode) in modeLabels" :key="mode" :value="mode">
                {{ label }}
              </option>
            </select></label
          >
          <p id="personal-location-mode-help" class="personal-cooperation-note">
            {{ modeHelp[choice.mode] }}
          </p>
          <CityPicker
            v-if="choice.mode === 'SELECTED_CITIES'"
            v-model="choice.cityIds"
            :known="data.cities"
            :unavailable="data.unavailableCityIds"
            :disabled="disabled"
          />
          <p v-if="!canSubmit(data, choice) && !inconsistent" role="alert">
            请核对1～5个启用城市；旧清单含停用项时仍可保持清单不变降低授权。
          </p>
          <label class="personal-cooperation-check"
            ><input
              id="personal-location-use"
              v-model="choice.useForMatching"
              type="checkbox"
            />允许个人接受城市用于匹配</label
          >
          <label class="personal-cooperation-check"
            ><input
              id="personal-location-display"
              v-model="choice.displaySummary"
              type="checkbox"
            />允许展示个人接受城市摘要</label
          >
          <p class="personal-cooperation-note">
            展示必须同时允许匹配使用。撤销使用时，请同时取消展示；页面不会替你自动调整。
          </p>
          <p v-if="inconsistent" role="alert" class="personal-cooperation-validation">
            摘要展示尚未允许匹配使用。请取消展示，或重新允许使用，再保存。
          </p>
          <p class="personal-cooperation-note">
            仅有效成年账号可开启授权，其他年龄只能私人保存或关闭授权。这不会开启被发现、邀请接收或履历公开，也不会扩大原四类字段授权。
          </p>
          <p v-if="dirty" role="status">本页有尚未保存的选择。</p>
          <label class="personal-cooperation-check personal-cooperation-confirm"
            ><input
              id="personal-location-confirm"
              v-model="confirmed"
              type="checkbox"
              :disabled="!dirty || inconsistent"
            />确认保存本次个人接受城市与授权</label
          >
        </fieldset>
        <ElButton type="primary" native-type="submit" :disabled="!canSave" :loading="busy"
          >保存个人接受城市</ElButton
        >
        <p class="personal-cooperation-note personal-cooperation-footer">
          本页表示合作意愿，不是常住地。授权资料可用于学术、科技、创业、艺术类的单岗位地点条件预览，尚无实际摘要展示。开启授权不代表资料充足，不改变申请、邀请和入队规则。
        </p>
        <p v-if="data.version >= Number.MAX_SAFE_INTEGER" role="alert">
          版本无法安全编辑，请联系支持核对。
        </p>
      </form>
    </ReadState>
  </div>
</template>
