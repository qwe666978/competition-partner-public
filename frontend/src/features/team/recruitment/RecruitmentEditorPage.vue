<script setup lang="ts">
import TeamRequirementLinks from '../TeamRequirementLinks.vue'
import { computed, ref, watch } from 'vue'
import { usePublishScratch } from '../publish/scratch'
import PublicationSteps from '../publish/PublicationSteps.vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { ElButton } from 'element-plus'
import { recruitmentApi } from './api'
import {
  emptyForm,
  fromDraft,
  buildSave,
  canSave,
  positionMemberCount,
  baselinePositions,
} from './form'
import PositionsEditor from './PositionsEditor.vue'
import { matchingProfileApi } from '../../user/matching-profile/api'
import { moderationApi } from '../../competition/moderation/api'
import type { PublicCompetition } from '../../competition/moderation/types'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { actionKeys, formatTime } from '../../competition/moderation/actionKeys'
import { ApiError, errorMessage } from '../../../api/http'
import FeedbackAlert from '../../../components/FeedbackAlert.vue'
import '../team.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const router = useRouter(),
  scratch = usePublishScratch(),
  resumed = ref(false)
const form = ref(emptyForm()),
  acknowledged = ref(false),
  busy = ref(false),
  saved = ref(false),
  conflict = ref(false),
  feedback = ref(''),
  refreshConfirm = ref(false),
  baseline = ref(''),
  keys = actionKeys()
async function load() {
  const [draft, options] = await Promise.all([
    recruitmentApi.read(id.value),
    matchingProfileApi.options(),
  ])
  let source: PublicCompetition | null = null
  let sourceError = ''
  try {
    source = await moderationApi.publicDetail(draft.team.scopeId)
  } catch (cause) {
    sourceError = errorMessage(cause)
  }
  return { draft, options, source, sourceError }
}
const { session, data, loading, error, status, capture, current, reload, retry } = usePageRead(
  load,
  { private: true, key: () => id.value },
)
watch([() => session.user?.id, () => session.authGeneration, id], () => {
  resumed.value = false
  form.value = emptyForm()
  baseline.value = ''
  acknowledged.value = false
  busy.value = false
  saved.value = false
  conflict.value = false
  feedback.value = ''
  refreshConfirm.value = false
  keys.clear()
})
watch(data, (value) => {
  if (value) {
    form.value = fromDraft(value.draft)
    baseline.value = JSON.stringify(form.value)
    const copy = canSave(value.draft, value.source)
      ? scratch.restore('positions', id.value, String(value.draft.team.version))
      : undefined
    resumed.value = !!copy
    if (copy) form.value = copy
    acknowledged.value = false
  }
})
const permitted = computed(() => !!data.value && canSave(data.value.draft, data.value.source))
const occupancyUnavailable = computed(() => {
  const draft = data.value?.draft
  return draft
    ? baselinePositions(draft).some(
        (p) => positionMemberCount(baselinePositions(draft), p.code) === null,
      )
    : false
})
const seats = computed(() =>
  form.value.positions.reduce(
    (sum, position) => sum + (Number.isInteger(position.targetCount) ? position.targetCount : 0),
    0,
  ),
)
const dirty = computed(() => !!baseline.value && JSON.stringify(form.value) !== baseline.value)
const next = computed(() => `/account/teams/${id.value}/publish`)
const savedPositions = computed(
  () => !!data.value?.draft.captainPositionCode && !!data.value.draft.positions.length,
)
watch(
  form,
  () => {
    if (!data.value || !permitted.value || !session.user || busy.value || conflict.value) return
    if (dirty.value)
      scratch.keep('positions', id.value, String(data.value.draft.team.version), form.value)
    else scratch.forget('positions', id.value)
  },
  { deep: true },
)
async function readCurrent() {
  scratch.forget('positions', id.value)
  const snapshot = capture()
  refreshConfirm.value = false
  await reload()
  if (current(snapshot) && !error.value) {
    conflict.value = false
    saved.value = false
    acknowledged.value = false
    feedback.value = ''
  }
}
function requestReload() {
  if (dirty.value) refreshConfirm.value = true
  else void readCurrent()
}
async function save(continueToGuide = false) {
  if (
    !data.value?.source ||
    !permitted.value ||
    !session.user ||
    busy.value ||
    saved.value ||
    conflict.value
  )
    return
  let body
  try {
    body = buildSave(
      form.value,
      data.value.draft,
      data.value.source,
      data.value.options,
      acknowledged.value,
    )
  } catch (cause) {
    feedback.value = cause instanceof Error ? cause.message : '请检查表单内容。'
    return
  }
  const snapshot = capture()
  busy.value = true
  feedback.value = ''
  try {
    await recruitmentApi.save(id.value, body, keys.forRequest('recruitment-save', id.value, body))
    if (!current(snapshot)) return
    saved.value = true
    scratch.forget('positions', id.value)
    if (continueToGuide) {
      const failure = await router.push(next.value)
      if (!failure || !current(snapshot)) return
    }
    await reload()
    if (current(snapshot)) {
      feedback.value = error.value
        ? '草稿已保存，但最新记录未读取，请刷新，不要重复提交。'
        : '私有招募草稿已保存，公开内容以审核状态为准。'
      if (!error.value) saved.value = false
    }
  } catch (cause) {
    if (current(snapshot)) {
      feedback.value = errorMessage(cause)
      conflict.value = cause instanceof ApiError && cause.status === 409
      if (cause instanceof ApiError && [401, 403, 404].includes(cause.status)) {
        scratch.forget('positions', id.value)
        status.value = cause.status
        error.value = feedback.value
        data.value = null
        form.value = emptyForm()
        baseline.value = ''
        acknowledged.value = false
        keys.clear()
      }
    }
  } finally {
    if (current(snapshot)) busy.value = false
  }
}
</script>
<template>
  <div class="page-container account-page moderation-page">
    <div class="breadcrumb">
      <RouterLink to="/account/teams">我的团队</RouterLink><span>/</span
      ><RouterLink :to="`/account/teams/${id}`">团队详情</RouterLink><span>/</span
      ><span>私有招募草稿</span>
    </div>
    <PublicationSteps :step="3" />
    <div class="page-title-row">
      <div>
        <h1>编辑私有招募草稿</h1>
        <p>当前仅队长本人可见。保存不等于提交审核、公开招募或官方报名。</p>
      </div>
      <ElButton :disabled="busy" @click="requestReload">重新读取草稿</ElButton>
    </div>
    <FeedbackAlert
      :message="feedback"
      :type="
        saved && error ? 'warning' : feedback.startsWith('私有招募草稿已保存') ? 'success' : 'error'
      "
    />
    <section v-if="refreshConfirm" class="form-card" role="alert">
      <p>重新读取会替换尚未保存的修改，是否继续？</p>
      <ElButton :disabled="busy" @click="readCurrent">确认丢弃并重新读取</ElButton
      ><ElButton @click="refreshConfirm = false">保留修改</ElButton>
    </section>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.user ? requestReload() : retry()"
      ><section v-if="data" class="form-card team-content recruitment-content">
        <p>
          当前有效成员 {{ data.draft.team.memberCount }} 人（含队长） · 团队版本
          {{ data.draft.team.version }}
        </p>
        <p v-if="!permitted" role="status">
          当前团队或关联赛事不支持保存。请核对状态及关联赛事版本；赛事来源变化时先到来源预检处理。{{
            data.sourceError
          }}
        </p>
        <p v-if="data.draft.team.reviewStatus === 'PENDING'" role="status">
          招募已提交待处理，草稿已冻结。撤回后才能继续编辑。
        </p>
        <template v-if="data.source"
          ><h2>关联赛事与资格</h2>
          <p>{{ data.source.content.title }} · 已审第{{ data.source.revisionNo }}版</p>
          <p class="team-text">{{ data.source.content.eligibilityText }}</p>
          <p>报名截止 {{ formatTime(data.source.content.registrationClosesAt) }}</p></template
        >
        <details class="policy" :open="!permitted || data.draft.team.memberCount > 1">
          <summary>核对赛事来源、岗位变动和已有提交</summary>
          <p class="team-text">
            建队来源 #{{ data.draft.team.creationCompetitionRevisionId ?? '待核对' }} ·
            当前工作稿来源 #{{
              data.draft.team.competitionRevisionId
            }}。来源更新不会改写建队历史，招募仍须单独送审。
          </p>
          <p v-if="data.draft.team.lifecycle === 'ACTIVE'">
            <RouterLink :to="`/account/teams/${id}/source-migration`" class="text-link"
              >核对并更新赛事来源</RouterLink
            >
          </p>
          <p class="team-text">
            保留当前队长主岗位。空岗可以从工作稿停用并恢复；新审核通过后才正式退役，历史及旧快照保留。私有保存不替换旧公开；提交复审后暂停公开，撤回或驳回不恢复。
          </p>
          <p v-if="data.draft.team.memberCount > 1" id="member-edit-policy" class="team-text">
            多人团队的总容量和岗位目标不得低于实际占用，现有成员及历史保留，不调整成员岗位。各岗位占用由服务器在保存时重新核对；有有效成员的岗位不能停用。编辑期间仍可能有成员变动。
          </p>
          <p v-if="data.draft.team.memberCount > 1">
            <RouterLink :to="`/account/teams/${id}/members`" class="text-link"
              >查看当前队内成员</RouterLink
            >
          </p>
          <p>
            <RouterLink :to="`/account/teams/${id}/submissions`" class="text-link"
              >查看招募提交记录</RouterLink
            >
          </p>

          <p>团队和岗位设置共用同一版本。请先保存本页修改，再进入其他设置。</p>
          <TeamRequirementLinks
            :team-id="id"
            :category="
              data.source?.revisionId === data.draft.team.competitionRevisionId
                ? data.source?.content.categoryCode
                : undefined
            "
          />
        </details>
        <form class="team-form" @submit.prevent="save()">
          <p v-if="dirty" role="status">
            本页有尚未保存的修改；停用和恢复须保存后才写入工作稿。{{
              resumed ? '已恢复暂存输入' : '输入已暂存'
            }}，仅在本标签页同版本有效，刷新或退出后清空。
          </p>
          <fieldset :disabled="busy || saved || conflict || !permitted || loading">
            <legend>团队与合作安排</legend>
            <label for="recruit-name">团队名称</label
            ><input id="recruit-name" v-model="form.name" maxlength="100" required />
            <label for="recruit-goal">合作目标</label
            ><textarea id="recruit-goal" v-model="form.goal" rows="3" maxlength="1000" required />
            <label for="recruit-capacity">团队容量（含队长）</label
            ><input
              id="recruit-capacity"
              v-model.number="form.capacity"
              type="number"
              :min="Math.max(data.source?.content.minMembers ?? 1, data.draft.team.memberCount)"
              max="100"
              step="1"
              required
            />
            <label for="recruit-deadline">招募截止（本机时区）</label
            ><input
              id="recruit-deadline"
              v-model="form.deadline"
              type="datetime-local"
              step="1"
              required
            />
            <label for="recruit-mode">合作方式</label
            ><select id="recruit-mode" v-model="form.cooperationMode" required>
              <option value="">请选择合作方式</option>
              <option value="ONLINE">线上</option>
              <option value="OFFLINE">线下</option>
              <option value="HYBRID">混合</option>
            </select>
            <label for="recruit-city">城市说明（线下/混合必填）</label
            ><input id="recruit-city" v-model="form.cityText" maxlength="100" />
            <p>只填写城市或大致范围，不填家庭住址、联系方式或精确位置。</p>
            <p class="seat-count" role="status">
              岗位名额已分配 {{ seats }} / {{ form.capacity }} 人（含队长）
              <template v-if="seats < form.capacity"
                >，还需分配 {{ form.capacity - seats }} 人。</template
              >
              <template v-else-if="seats > form.capacity"
                >，超出容量 {{ seats - form.capacity }} 人。</template
              >
              <template v-if="!form.positions.length"
                >请点击下方“添加岗位”，再选择队长主岗位。</template
              >
            </p>
            <PositionsEditor
              v-model="form.positions"
              v-model:omitted="form.omittedPositions"
              v-model:captain="form.captainPositionCode"
              :skills="data.options.skills"
              :protected-code="data.draft.captainPositionCode"
              :fixed-captain="data.draft.team.memberCount > 1"
              :baseline-positions="baselinePositions(data.draft)"
            />
            <p>
              技能等级与要求是自填声明。岗位推荐使用审核通过的招募要求。编辑私有草稿不会改写已审内容。
            </p>
            <label class="team-confirm"
              ><input
                v-model="acknowledged"
                type="checkbox"
              />我已核对资格、岗位人数和队长主岗位，参赛资格仍须向主办方确认</label
            >
            <div class="guide-actions">
              <RouterLink
                v-if="permitted && savedPositions && !dirty && !conflict && !busy && !saved"
                :to="next"
                class="button-link primary"
                >下一步 · 匹配要求</RouterLink
              >
              <ElButton
                v-else
                type="primary"
                :disabled="
                  !acknowledged || busy || saved || conflict || !permitted || occupancyUnavailable
                "
                @click="save(true)"
                >保存并继续</ElButton
              >
              <ElButton
                native-type="submit"
                :loading="busy"
                :disabled="!acknowledged || saved || conflict || !permitted || occupancyUnavailable"
                >保存私有招募草稿</ElButton
              >
            </div>
          </fieldset>
          <p v-if="conflict" role="status">
            状态、版本或岗位占用不符合保存条件，保留了当前输入。请重新读取，核对成员人数与各岗位目标后再次确认保存。
          </p>
        </form>
      </section></ReadState
    >
  </div>
</template>
<style scoped>
.policy {
  margin-block: 18px;
  padding: 12px 0;
  border-block: 1px solid var(--line);
}
.policy summary {
  color: var(--brand);
  cursor: pointer;
  font-weight: 600;
}
.seat-count {
  background: #f2f5ff;
  color: #233c8d;
  padding: 12px 16px;
  border-radius: 8px;
  font-weight: 600;
}
.guide-actions {
  display: flex;
  gap: 12px;
  align-items: center;
  flex-wrap: wrap;
}
.recruitment-content {
  max-width: 960px;
}
.recruitment-content :deep(select) {
  width: 100%;
  padding: 12px;
  border: 1px solid var(--line);
  border-radius: 8px;
  font: inherit;
  color: var(--ink);
  background: #fff;
}
.recruitment-content :deep(.position-editor),
.recruitment-content :deep(.skill-requirement) {
  border-top: 1px solid var(--line);
  padding-top: 20px;
  margin-top: 20px;
}
.recruitment-content :deep(button.text-link) {
  justify-self: start;
  border: 0;
  background: transparent;
  padding: 8px 0;
  cursor: pointer;
  color: var(--brand);
}
.recruitment-content :deep(button:disabled) {
  cursor: default;
  opacity: 0.6;
}
.recruitment-content :deep(.omitted-positions) {
  border-top: 1px solid var(--line);
  margin-top: 24px;
  padding-top: 20px;
}
.recruitment-content :deep(.omitted-positions li) {
  margin-block: 20px;
  overflow-wrap: anywhere;
}
</style>
