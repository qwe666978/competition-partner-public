<script setup lang="ts">
import type { DraftPreview } from '../publish/api'
import { computed } from 'vue'
import { describe } from '../../matching/esports/api'
import TeamRegionSnapshot from '../game-region/TeamRegionSnapshot.vue'
import PositionExperienceSnapshot from '../position-experience/PositionExperienceSnapshot.vue'
import PositionSportSnapshot from '../position-sport/PositionSportSnapshot.vue'
import PositionSportLevelSnapshot from '../position-sport-level/PositionSportLevelSnapshot.vue'
import TeamSportSnapshot from '../sport/TeamSportSnapshot.vue'
import TeamPlatformSnapshot from '../game-platform/TeamPlatformSnapshot.vue'
import TeamGameSnapshot from '../game/TeamGameSnapshot.vue'
import TeamVenueSnapshot from '../sport-venues/TeamVenueSnapshot.vue'
import type { SubmissionSnapshot } from './api'
import { submissionLabel } from './api'
import { formatTime } from '../../competition/moderation/actionKeys'
import '../team.css'
import MatchingTagsSnapshot from '../matching-tags/MatchingTagsSnapshot.vue'
import ScheduleSnapshot from '../schedule/ScheduleSnapshot.vue'
import PositionCooperationSnapshot from '../position-cooperation/PositionCooperationSnapshot.vue'
import '../position-cooperation/position-cooperation.css'
import PositionTimeSnapshot from '../position-time/PositionTimeSnapshot.vue'
import PositionLocationSnapshot from '../position-location/PositionLocationSnapshot.vue'
import '../position-time/position-time.css'
const props = defineProps<{ snapshot: SubmissionSnapshot | DraftPreview }>()
// 预览使用工作稿的团队字段。只有真正的送审快照才显示审核信息。
const snapshot = computed(() => {
  const source = props.snapshot
  return 'team' in source ? { ...source, ...source.team } : source
})
const area = computed(() =>
  'team' in props.snapshot ? props.snapshot.team.categoryCode : undefined,
)
const showKnowledge = computed(
  () => !area.value || ['ACADEMIC', 'TECHNOLOGY', 'ENTREPRENEURSHIP', 'ARTS'].includes(area.value),
)
const mode = (value: string | null) =>
  ({ ONLINE: '线上', OFFLINE: '线下', HYBRID: '线上与线下' })[value ?? ''] ?? '待确认'
const domain = (value: string) =>
  ({
    ACADEMIC: '学术知识',
    TECHNOLOGY: '科技创新',
    ENTREPRENEURSHIP: '创新创业',
    ARTS: '艺术设计',
    SPORTS: '体育竞技',
    ESPORTS: '电竞',
    OTHER: '其他',
  })[value] ?? '领域待确认'
</script>
<template>
  <section class="form-card team-content recruitment-snapshot">
    <h2>{{ snapshot.name }}</h2>
    <template v-if="'submittedVersion' in snapshot">
      <p>
        {{ submissionLabel(snapshot.state) }} · 提交时团队版本 {{ snapshot.submittedVersion }} ·
        {{
          snapshot.state === 'APPROVED'
            ? '历史审核记录，当前可见性以实时条件为准'
            : '该次提交未公开'
        }}
      </p>
      <p>
        提交于 {{ formatTime(snapshot.createdAt)
        }}<template v-if="snapshot.closedAt">
          · 关闭于 {{ formatTime(snapshot.closedAt) }}</template
        >
      </p>
    </template>
    <p v-else>
      私有工作稿 · 版本 {{ snapshot.version }} · {{ snapshot.memberCount }} 位有效成员（含队长）
    </p>
    <p>关联届次赛道 #{{ snapshot.scopeId }} · 依据赛事修订 #{{ snapshot.competitionRevisionId }}</p>
    <p>站内招募记录不证明官方报名、参赛资格或获奖。</p>
    <h3>合作目标</h3>
    <p class="team-text">{{ snapshot.goal }}</p>
    <MatchingTagsSnapshot :matching="snapshot.matching" />
    <ScheduleSnapshot :schedule="snapshot.schedule" />
    <TeamSportSnapshot v-if="!area || area === 'SPORTS'" :requirement="snapshot.sportRequirement" />
    <template v-if="!area || area === 'ESPORTS'">
      <TeamGameSnapshot :requirement="snapshot.gameRequirement" />
      <TeamPlatformSnapshot
        :requirement="snapshot.gamePlatformRequirement"
        :game="snapshot.gameRequirement"
      />
      <TeamRegionSnapshot
        :requirement="snapshot.gameRegionRequirement"
        :platform="snapshot.gamePlatformRequirement"
        :game="snapshot.gameRequirement"
      />
    </template>
    <TeamVenueSnapshot
      v-if="!area || area === 'SPORTS'"
      :requirement="snapshot.sportVenueRequirement"
    />
    <p>
      容量 {{ snapshot.capacity }} 人（含队长） · 招募截止
      {{ formatTime(snapshot.recruitmentDeadline) }}
    </p>
    <p>
      合作方式：{{ mode(snapshot.cooperationMode)
      }}<template v-if="snapshot.cityText"> · {{ snapshot.cityText }}</template>
    </p>
    <h3>岗位与技能要求</h3>
    <p>
      {{
        'submittedVersion' in snapshot ? '岗位时间为送审时的声明' : '岗位时间为当前已保存的声明'
      }}，不代表成员承诺；硬下限仅用于后续匹配，不改变入队规则。
    </p>
    <p v-if="!Array.isArray(snapshot.positions) || !snapshot.positions.length" role="alert">
      岗位时间要求未能完整读取，不能按未填写处理。请重新读取完整快照。
    </p>
    <section
      v-for="position in Array.isArray(snapshot.positions) ? snapshot.positions : []"
      :key="position.id"
      class="snapshot-position"
    >
      <h4>
        {{ position.title }} · {{ position.targetCount }} 人<template
          v-if="position.code === snapshot.captainPositionCode"
        >
          · 队长主岗位</template
        >
      </h4>
      <p class="team-text">{{ position.requirementsText || '未填写额外岗位说明' }}</p>
      <PositionTimeSnapshot :requirement="position.timeRequirement" />
      <PositionExperienceSnapshot
        v-if="showKnowledge"
        :requirement="position.experienceRequirement"
      />
      <PositionCooperationSnapshot
        v-if="showKnowledge"
        :requirement="position.cooperationRequirement"
      />
      <PositionLocationSnapshot v-if="showKnowledge" :requirement="position.locationRequirement" />
      <PositionSportSnapshot
        v-if="!area || area === 'SPORTS'"
        :requirement="position.sportPositionRequirement"
      />
      <PositionSportLevelSnapshot
        v-if="!area || area === 'SPORTS'"
        :requirement="position.sportLevelRequirement"
      />
      <p v-if="position.esportsRequirement">
        电竞要求 · {{ describe(position.esportsRequirement) }}
      </p>
      <p v-if="!position.skills.length">此岗位未设置技能要求。</p>
      <ul v-else>
        <li v-for="skill in position.skills" :key="skill.skillId">
          {{ skill.name }}（{{ domain(skill.domain) }}） · 等级 {{ skill.requiredLevel }} · 重要度
          {{ skill.importance }} · {{ skill.hardRequired ? '硬性要求' : '偏好要求' }}
        </li>
      </ul>
    </section>
    <template v-if="'closeReason' in snapshot && snapshot.closeReason"
      ><h3>关闭说明</h3>
      <p class="team-text">{{ snapshot.closeReason }}</p></template
    >
  </section>
</template>
