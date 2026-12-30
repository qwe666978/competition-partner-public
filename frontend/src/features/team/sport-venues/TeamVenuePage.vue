<script setup lang="ts">
import { computed, reactive } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { useTeamVenueEditor } from './useTeamVenueEditor'
import TeamVenueCatalog from './TeamVenueCatalog.vue'
import ReadState from '../../competition/moderation/ReadState.vue'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import '../team.css'
import '../../user/personal-sport/personal-sport.css'
import './team-venues.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const e = reactive(useTeamVenueEditor(() => id.value))
function mode(event: Event) {
  const target = event.target
  if (target && 'value' in target && (target.value === 'UNKNOWN' || target.value === 'SELECTED'))
    e.setMode(target.value)
}
</script>
<template>
  <div class="page-container account-page team-venue-page">
    <div class="breadcrumb">
      <RouterLink :to="`/account/teams/${id}`">团队详情</RouterLink><span>/</span
      ><span>团队体育场地</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>团队体育场地</h1>
        <p>当前队长填写统一场地要求，保存到私有工作稿，送审时冻结。</p>
      </div>
      <ElButton :disabled="e.busy || e.loading" @click="e.requestReload">重新读取团队场地</ElButton>
    </div>
    <FeedbackAlert
      :message="e.feedback"
      :type="
        e.feedback.startsWith('团队场地已保存') || e.feedback.startsWith('团队场地原回执已恢复')
          ? 'success'
          : e.saved
            ? 'warning'
            : 'error'
      "
    />
    <section v-if="e.discard" class="form-card team-content" role="alert">
      <p>重新读取会放弃本页未保存选择和未确认请求，是否继续？</p>
      <ElButton :disabled="e.busy" @click="e.readCurrent">确认放弃并重新读取</ElButton
      ><ElButton @click="e.discard = false">保留本页选择</ElButton>
    </section>
    <ReadState
      :loading="e.loading || e.session.loading"
      :error="e.error || e.session.error"
      :status="e.status"
      :login="!e.session.user && !e.session.error"
      @retry="e.session.user ? e.requestReload() : e.retry()"
    >
      <section v-if="e.data" class="form-card team-content sport-settings-section">
        <h2>{{ e.data.team.name }}</h2>
        <p>读取时团队版本 {{ e.data.draft.teamVersion }} · {{ e.data.draft.reviewStatus }}</p>
        <p>
          与招募正文、岗位及时间共用团队版本。保存不公开、不自动送审；提交复审时才暂停旧已审招募。
        </p>
        <p v-if="!e.coherent" role="alert">两次读取的团队版本或状态不一致，请重新读取后再编辑。</p>
        <p v-else-if="!e.ready" role="status">
          当前团队、来源、截止或审核状态不支持保存；待审须先撤回，已审须先开启招募修订。{{
            e.data.sourceError
          }}
        </p>
        <h3>已保存要求</h3>
        <p v-if="e.data.draft.sportVenueRequirement.mode === 'UNKNOWN'">未填写</p>
        <template v-else
          ><p>
            {{ e.data.draft.sportVenueRequirement.city?.regionName }} ·
            {{ e.data.draft.sportVenueRequirement.city?.cityName
            }}<span v-if="!e.data.draft.sportVenueRequirement.city?.enabled">（城市已停用）</span> ·
            接受任一场地
          </p>
          <ul aria-label="已保存团队场地">
            <li v-for="v in e.data.draft.sportVenueRequirement.venues" :key="v.id">
              {{ v.name }} · {{ v.code }}<span v-if="!v.enabled">（已停用）</span>
            </li>
          </ul></template
        >
        <form class="team-form" @submit.prevent="e.save(false)">
          <fieldset :disabled="e.disabled">
            <legend>本次场地要求</legend>
            <label for="team-venue-mode">声明方式</label
            ><select id="team-venue-mode" :value="e.choice.mode" @change="mode">
              <option value="UNKNOWN">未填写</option>
              <option value="SELECTED" :disabled="!e.sportsDomain">指定城市及场地</option>
            </select>
            <p v-if="!e.sportsDomain">
              仅体育领域可指定场地；过时声明可明确清空，不从四类知识领域城市偏好推断。
            </p>
            <template v-if="e.choice.mode === 'SELECTED'">
              <TeamVenueCatalog
                :key="`${id}/${e.session.user?.id}/${e.session.authGeneration}`"
                :team-id="id"
                :city="e.city"
                :ids="e.choice.venueIds"
                :disabled="e.disabled"
                @city="e.chooseCity"
                @toggle="e.toggle"
                @catalog="e.catalog"
                @busy="e.catalogBusy = $event"
                @unavailable="e.catalogUnavailable = $event"
              />
              <h3>本次已选场地（{{ e.choice.venueIds.length }}/5）</h3>
              <p v-if="!e.choice.venueIds.length">尚未选择场地；不会自动按不限场地保存。</p>
              <ul aria-label="本次已选团队场地">
                <li v-for="v in e.selected" :key="v.id">
                  {{ v.name }} · {{ v.code }}<span v-if="!v.enabled">（已停用）</span>
                  <ElButton :disabled="e.disabled" @click="e.remove(v.id)"
                    >移除 {{ v.name }}</ElButton
                  >
                </li>
              </ul>
              <p
                v-if="
                  e.city?.enabled === false ||
                  e.selected.some((v) => !v.enabled) ||
                  e.catalogUnavailable
                "
                role="alert"
              >
                所选城市或场地当前不可用，请改选启用项或选择未填写清空；旧私人要求仍保留。
              </p>
            </template>
            <p v-if="e.dirty" role="status">本页有未保存的场地要求。</p>
            <label class="sport-check"
              ><input
                id="team-venue-confirm"
                v-model="e.confirmed"
                type="checkbox"
                :disabled="!e.dirty || !e.valid"
              />确认保存本次团队场地要求</label
            >
          </fieldset>
          <ElButton
            type="primary"
            native-type="submit"
            :disabled="e.disabled || !e.confirmed || !e.dirty || !e.valid"
            :loading="e.busy"
            >保存团队场地</ElButton
          >
        </form>
        <div v-if="e.uncertain" role="alert">
          <p>原请求已固定，恢复回执不会恢复旧内容或覆盖当前新状态。</p>
          <ElButton :disabled="e.busy || e.loading" @click="e.save(true)">恢复原请求回执</ElButton>
        </div>
        <p>
          接受任一所选场地，不要求全部到场。不读取个人可达资料，不代表成员承诺、场地预订或官方资格，不改变申请入队规则。
        </p>
      </section>
    </ReadState>
  </div>
</template>
