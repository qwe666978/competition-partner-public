import { computed, ref, watch, type Ref } from 'vue'
import type { PublicCompetition } from '../moderation/types'
import { registrationLabels } from './search'
import { esportsEnabled } from '../../release/features'

/** Registration time and whether the platform can create a team are separate facts. */
export function registrationText(status: string, opens?: string | null, closes?: string | null) {
  if (status !== 'UNKNOWN') return registrationLabels[status] ?? '报名时间待核实'
  if (closes && !opens) return '报名开始时间待核实'
  if (opens && !closes) return '报名截止时间待核实'
  return '报名时间待核实'
}

const reasons: Record<string, string> = {
  INDIVIDUAL: '个人赛无需建队。',
  ENDED: '赛事已结束，可回看赛事资料。',
  CANCELLED: '赛事已取消，详情请查阅主办方公告。',
  SUSPENDED: '主办方已暂停报名，恢复后再查看组队安排。',
  CLOSED: '已过公布的报名截止时间，不能新建团队。',
  MISSING_DEADLINE: '缺少准确的报名截止时间，暂时无法设置招募期限。',
  MISSING_LIMITS: '团队人数规则尚未核实，暂时无法建队。',
}

// Older local packages omit teamCreationStatus. Fail closed on unknown
// statuses, and re-check expiry while the detail or creation form stays open.
export function creationBlock(event: PublicCompetition, now: number) {
  const c = event.content
  if (c.entryMode !== 'TEAM') return reasons.INDIVIDUAL
  if (event.teamCreationStatus && event.teamCreationStatus !== 'AVAILABLE')
    return Object.hasOwn(reasons, event.teamCreationStatus)
      ? reasons[event.teamCreationStatus]
      : '暂时无法核对建队条件，请刷新赛事。'
  if (c.eventProgress === 'CANCELLED' || c.eventProgress === 'ENDED')
    return reasons[c.eventProgress]
  if (c.registrationSuspension === 'SUSPENDED' || event.registrationStatus === 'SUSPENDED')
    return reasons.SUSPENDED
  const deadline = Date.parse(c.registrationClosesAt ?? '')
  if (!Number.isFinite(deadline)) return reasons.MISSING_DEADLINE
  if (event.registrationStatus === 'CLOSED' || deadline <= now) return reasons.CLOSED
  if (c.minMembers == null || c.maxMembers == null) return reasons.MISSING_LIMITS
  return ''
}

export function useTeamCreation(event: Ref<PublicCompetition | null>) {
  const now = ref(Date.now())
  watch(
    event,
    (snapshot, _, onCleanup) => {
      if (!snapshot) return
      const expires = Date.parse(snapshot.content.registrationClosesAt ?? '')
      let timer: ReturnType<typeof setTimeout> | undefined
      function update() {
        now.value = Date.now()
        const remaining = expires - now.value
        if (remaining > 0) timer = setTimeout(update, Math.min(remaining, 2_147_483_647))
      }
      update()
      onCleanup(() => clearTimeout(timer))
    },
    { immediate: true },
  )
  const teamEvent = computed(
    () =>
      event.value?.content.entryMode === 'TEAM' &&
      (esportsEnabled.value || event.value.content.categoryCode !== 'ESPORTS'),
  )
  const block = computed(() => {
    if (!event.value) return '尚未读取赛事。'
    if (event.value.content.categoryCode === 'ESPORTS' && !esportsEnabled.value)
      return '当前版本未开放电竞组队。'
    return creationBlock(event.value, now.value)
  })
  // The open detail, assistant and action must agree when the deadline passes.
  // A clock tick may close registration but must never claim that it opened.
  const registrationStatus = computed(() => {
    const row = event.value
    if (!row) return 'UNKNOWN'
    if (
      row.content.registrationSuspension === 'SUSPENDED' ||
      row.registrationStatus === 'SUSPENDED'
    )
      return 'SUSPENDED'
    return Date.parse(row.content.registrationClosesAt ?? '') <= now.value
      ? 'CLOSED'
      : row.registrationStatus
  })
  return {
    teamEvent,
    block,
    registrationStatus,
    eligible: computed(() => teamEvent.value && !block.value),
  }
}
