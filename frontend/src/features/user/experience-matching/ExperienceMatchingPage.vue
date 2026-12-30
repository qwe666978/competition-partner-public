<script setup lang="ts">
import { useSettingsLeave } from '../useSettingsLeave'
import { esportsEnabled } from '../../release/features'
import { computed, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { ElButton } from 'element-plus'
import { ApiError } from '../../../api/http'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { useReviewWrite } from '../../resume/useReviewWrite'
import ReadState from '../../competition/moderation/ReadState.vue'
import ReviewWriteControls from '../../resume/ReviewWriteControls.vue'
import { experienceMatchingApi } from './api'
import {
  labels,
  toChoice,
  command as bodyFor,
  validChoice,
  type Choice,
  type Receipt,
} from './model'
import '../../resume/resume.css'
import './experience-matching.css'
const { data, session, loading, error, status, reload, retry, capture, current } = usePageRead(
  () => experienceMatchingApi.read(),
  { private: true },
)
const choice = ref<Choice | null>(null),
  receipt = ref<Receipt | null>(null),
  discard = ref(false)
let ageDenied = false
const command = useReviewWrite(
  () => `${session.user?.id}:${session.authGeneration}`,
  (code, message) => {
    if (code === 403 && ageDenied) {
      ageDenied = false
      return
    }
    data.value = null
    choice.value = null
    receipt.value = null
    error.value = message
    status.value = code
  },
)
const locked = computed(
  () =>
    loading.value ||
    session.loading ||
    !!session.error ||
    !session.user ||
    !!error.value ||
    command.state.busy ||
    command.state.uncertain ||
    command.state.blocked ||
    command.state.done,
)
const dirty = computed(
  () =>
    !command.state.done &&
    !!data.value &&
    !!choice.value &&
    JSON.stringify(choice.value) !== JSON.stringify(toChoice(data.value)),
)
useSettingsLeave(
  () => command.state.busy,
  () => dirty.value || command.state.uncertain,
)
const invalid = computed(
  () =>
    !choice.value ||
    !validChoice(choice.value) ||
    !!data.value?.domains.some(
      (d) =>
        d.state === 'SELF_REPORTED' && choice.value!.zeroExperienceDomains.includes(d.categoryCode),
    ),
)
watch(data, (value) => {
  if (value) choice.value = toChoice(value)
})
watch(
  choice,
  () => {
    if (!command.state.busy && !command.state.uncertain) command.state.confirmed = false
  },
  { deep: true, flush: 'sync' },
)
watch(
  [() => session.user?.id, () => session.authGeneration],
  () => {
    data.value = null
    choice.value = null
    receipt.value = null
    discard.value = false
    ageDenied = false
  },
  { flush: 'sync' },
)
watch(status, (code) => {
  if ([401, 403, 404].includes(code)) {
    data.value = null
    choice.value = null
    receipt.value = null
  }
})
async function reread() {
  if (command.state.busy || loading.value) return
  discard.value = false
  receipt.value = null
  choice.value = null
  data.value = null
  command.reset()
  await reload()
}
function requestRead() {
  if (dirty.value || command.state.uncertain || command.state.confirmed) discard.value = true
  else void reread()
}
async function save() {
  if (
    locked.value ||
    !data.value ||
    !choice.value ||
    invalid.value ||
    !dirty.value ||
    !command.state.confirmed ||
    data.value.version >= Number.MAX_SAFE_INTEGER
  )
    return
  const body = bodyFor(data.value, choice.value),
    snapshot = capture()
  await command.run(async (key) => {
    ageDenied = false
    try {
      const result = await experienceMatchingApi.save(body, key)
      if (current(snapshot)) {
        receipt.value = result
        data.value = null
        choice.value = null
      }
      return '保存回执已确认。回执不代表当前授权或当前经历数，请重新读取当前状态。'
    } catch (cause) {
      if (current(snapshot))
        ageDenied =
          cause instanceof ApiError &&
          cause.status === 403 &&
          cause.details.code === 'AGE_FLOW_UNAVAILABLE'
      throw cause
    }
  })
}
</script>
<template>
  <div class="page-container account-page resume-page experience-matching-page">
    <div class="page-title-row">
      <div>
        <h1>经验匹配设置</h1>
        <p>分别管理经验使用授权和零经验声明，所有状态仅供本人核对。</p>
      </div>
      <ElButton :disabled="loading || command.state.busy" @click="requestRead"
        >重新读取当前状态</ElButton
      >
    </div>
    <nav class="resume-link-nav" aria-label="经验资料导航">
      <RouterLink to="/account/experiences">我的私有经历</RouterLink
      ><RouterLink to="/account/matching-consent">其他匹配字段授权</RouterLink>
    </nav>
    <section v-if="discard" class="form-card" role="alert">
      <p>重新读取会放弃本页选择和原请求恢复记录，不会撤销服务器可能已保存的结果。</p>
      <ElButton @click="reread">确认放弃并重新读取</ElButton
      ><ElButton @click="discard = false">保留本页选择</ElButton>
    </section>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.user ? requestRead() : retry()"
    >
      <section v-if="data && choice" class="form-card resume-content">
        <p>
          本次读取：设置版本
          {{ data.version }}。经历数来自各条经历的当前版本，历史修订、奖项和材料不会重复计数。
        </p>
        <form @submit.prevent="save">
          <fieldset :disabled="locked" class="experience-grants">
            <legend>独立授权</legend>
            <label
              ><input
                id="experience-use"
                type="checkbox"
                v-model="choice.useForMatching"
              />允许将同领域自填经历数用于匹配</label
            >
            <label
              ><input
                id="experience-display"
                type="checkbox"
                v-model="choice.displaySummary"
              />允许展示经验摘要</label
            >
            <p v-if="invalid" role="alert">
              展示摘要必须同时允许匹配使用；撤销使用时请同时取消展示。
            </p>
            <p>
              默认关闭，只有有效成年账号可开启，其他年龄仍可关闭。不会改变发现、邀请、履历或材料授权。
            </p>
          </fieldset>
          <fieldset :disabled="locked" class="experience-domains">
            <legend>按领域核对与声明</legend>
            <p>
              没有记录不等于零经验。只有当前没有该领域经历时，才可明确声明零次；取消勾选会撤销该领域声明。
            </p>
            <table>
              <thead>
                <tr>
                  <th scope="col">领域</th>
                  <th scope="col">本次读取的状态</th>
                  <th scope="col">零声明选择</th>
                </tr>
              </thead>
              <tbody>
                <tr
                  v-for="domain in data.domains.filter(
                    (item) => esportsEnabled || item.categoryCode !== 'ESPORTS',
                  )"
                  :key="domain.categoryCode"
                >
                  <th scope="row">{{ labels[domain.categoryCode] }}</th>
                  <td>
                    {{
                      domain.state === 'SELF_REPORTED'
                        ? `${domain.count} 条（自填）`
                        : domain.state === 'DECLARED_ZERO'
                          ? '明确零次'
                          : '未声明'
                    }}
                  </td>
                  <td>
                    <label
                      ><input
                        type="checkbox"
                        :id="`zero-${domain.categoryCode}`"
                        v-model="choice.zeroExperienceDomains"
                        :value="domain.categoryCode"
                        :disabled="locked || domain.state === 'SELF_REPORTED'"
                      />声明{{ labels[domain.categoryCode] }}零次</label
                    >
                  </td>
                </tr>
              </tbody>
            </table>
          </fieldset>
          <p>
            新增经历或把经历改入某领域后，服务器会在同一事务取消该领域旧零声明。改出最后一条经历不会自动声明零次。
          </p>
          <p v-if="data.version >= Number.MAX_SAFE_INTEGER" role="alert">
            当前设置版本无法安全编辑，请联系维护人员核对。
          </p>
          <ReviewWriteControls
            :command="command"
            :disabled="locked || invalid || !dirty || data.version >= Number.MAX_SAFE_INTEGER"
            label="保存经验设置"
            confirmation="我已核对两个授权及全部领域零声明，确认保存"
            @confirm="command.state.confirmed = $event"
            @perform="save"
          />
        </form>
      </section>
      <section v-else-if="command.state.done && receipt" class="form-card resume-content">
        <h2>历史保存回执</h2>
        <p>
          已确认设置版本
          {{ receipt.version }}
          的保存回执。这里只显示历史回执，不显示当前经历数，也不据此恢复旧授权。
        </p>
        <ReviewWriteControls :command="command" label="保存经验设置" confirmation="" />
      </section>
    </ReadState>
    <p class="experience-boundary">
      授权后，同领域经历数可参与知识与创作类岗位推荐。队长推荐还需摘要展示授权，不能查看私有履历。经验适配不改变入队资格。自填经历与零声明不是官方参赛或获奖证明。
    </p>
  </div>
</template>
