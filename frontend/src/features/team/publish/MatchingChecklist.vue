<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink } from 'vue-router'
import type { DraftPreview } from './api'
import { esportsEnabled } from '../../release/features'

const props = defineProps<{ preview: DraftPreview }>()
type Job = DraftPreview['positions'][number]
type Row = { label: string; link: string; detail: string; started: boolean }

const rows = computed(() => {
  const d = props.preview
  const result: Row[] = []
  const add = (label: string, path: string, value?: string | null) =>
    result.push({
      label,
      link: `/account/teams/${d.team.id}/${path}?from=publish`,
      detail: value || '未填写',
      started: !!value,
    })
  const jobs = (label: string, path: string, has: (p: Job) => boolean) => {
    const n = d.positions.filter(has).length
    add(label, path, n ? `${n} / ${d.positions.length} 个岗位已设置` : null)
  }
  const count = d.matching.goals.length + d.matching.cooperationPreferences.length
  add('合作目标与偏好', 'matching', count ? `${count} 个标签` : null)
  add(
    '团队可合作时间',
    'schedule',
    d.schedule.availability.length ? `${d.schedule.availability.length} 个时段` : null,
  )
  jobs('岗位同步时间', 'position-time', (p) => p.timeRequirement.syncMode !== 'UNKNOWN')
  if (d.team.categoryCode === 'SPORTS') {
    add('运动项目', 'sport', d.sportRequirement?.sport?.name)
    add('可选场地', 'sport-venues', d.sportVenueRequirement?.mode === 'SELECTED' ? '已指定' : null)
    jobs(
      '运动位置',
      'position-sport',
      (p) => !!p.sportPositionRequirement && p.sportPositionRequirement.mode !== 'UNKNOWN',
    )
    jobs(
      '运动水平',
      'position-sport-level',
      (p) => !!p.sportLevelRequirement && p.sportLevelRequirement.mode !== 'UNKNOWN',
    )
  } else if (d.team.categoryCode === 'ESPORTS' && esportsEnabled.value) {
    add('游戏', 'game', d.gameRequirement?.game?.name)
    add('平台', 'game-platform', d.gamePlatformRequirement?.platform?.name)
    add('区服', 'game-region', d.gameRegionRequirement?.mode === 'SELECTED' ? '已指定' : null)
    jobs('位置与赛季段位', 'game-jobs', (p) => !!p.esportsRequirement)
  } else if (
    ['ACADEMIC', 'TECHNOLOGY', 'ENTREPRENEURSHIP', 'ARTS'].includes(d.team.categoryCode ?? '')
  ) {
    jobs('合作方式', 'position-cooperation', (p) => p.cooperationRequirement !== 'UNKNOWN')
    jobs('合作城市', 'position-location', (p) => p.locationRequirement.mode !== 'UNKNOWN')
    jobs('同领域经验', 'position-experience', (p) => p.experienceRequirement.mode !== 'UNKNOWN')
  }
  return result
})
</script>
<template>
  <section class="guide-checklist form-card" aria-labelledby="guide-title">
    <h2 id="guide-title">填写匹配要求</h2>
    <p>这些选项有助于解释推荐。没有要求时可以跳过，未填写的内容仍按未知处理。</p>
    <ul>
      <li v-for="row in rows" :key="row.label">
        <RouterLink :to="row.link"
          ><strong>{{ row.label }}</strong>
          <span :class="{ started: row.started }">{{ row.detail }}</span>
          <span class="edit"
            >{{ row.started ? '修改' : '填写' }} <span aria-hidden="true">›</span></span
          >
        </RouterLink>
      </li>
    </ul>
  </section>
</template>
<style scoped>
.guide-checklist ul {
  padding: 0;
  margin: 18px 0 0;
  list-style: none;
}
.guide-checklist li {
  border-top: 1px solid var(--line);
}
.guide-checklist a {
  display: grid;
  grid-template-columns: minmax(155px, 1fr) minmax(150px, 1fr) auto;
  align-items: center;
  gap: 16px;
  padding: 14px 8px;
  color: var(--muted);
  overflow-wrap: anywhere;
}
.guide-checklist strong {
  color: var(--ink);
  font-weight: 600;
}
.guide-checklist a:hover {
  background: #f5f7fe;
}
.guide-checklist .started {
  color: #136650;
}
.edit {
  color: var(--brand);
  font-weight: 600;
}
</style>
