<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { ElButton } from 'element-plus'
import { invitationApi, invitationLabel } from './api'
import { usePageRead } from '../../competition/moderation/usePageRead'
import { formatTime } from '../../competition/moderation/actionKeys'
import ReadState from '../../competition/moderation/ReadState.vue'
import '../team.css'
import { requestStatuses, type RequestStatus } from '../requestFilters'
import {
  invitationDirections,
  invitationQuery,
  readInvitationQuery,
  type InvitationDirection,
} from './filters'
const route = useRoute(),
  router = useRouter()
const applied = computed(() => {
  try {
    return readInvitationQuery(route.query)
  } catch {
    return null
  }
})
const page = computed(() => applied.value?.page ?? 1),
  draftStatus = ref<RequestStatus>('ALL'),
  draftDirection = ref<InvitationDirection>('ALL')
const { session, data, loading, error, status, reload, retry } = usePageRead(
  () => {
    const query = readInvitationQuery(route.query)
    return query.direction === 'ALL'
      ? invitationApi.list(query.page, query.status)
      : invitationApi.list(query.page, query.status, query.direction)
  },
  { private: true, key: () => route.fullPath },
)
watch(
  () => route.fullPath,
  () => {
    draftStatus.value = applied.value?.status ?? 'ALL'
    draftDirection.value = applied.value?.direction ?? 'ALL'
  },
  { immediate: true },
)
let hadIdentity = !!session.user
watch([() => session.user?.id, () => session.authGeneration], () => {
  if (!hadIdentity) {
    hadIdentity = !!session.user
    return
  }
  draftStatus.value = 'ALL'
  draftDirection.value = 'ALL'
  void router.replace({ path: route.path, query: {} })
})
async function navigate(
  nextPage: number,
  nextStatus: RequestStatus,
  nextDirection: InvitationDirection = applied.value?.direction ?? 'ALL',
) {
  const target = { path: route.path, query: invitationQuery(nextPage, nextStatus, nextDirection) }
  if (router.resolve(target).fullPath === route.fullPath) await reload()
  else await router.push(target)
}
async function reset() {
  draftStatus.value = 'ALL'
  draftDirection.value = 'ALL'
  await navigate(1, 'ALL', 'ALL')
}
</script>
<template>
  <div class="page-container account-page moderation-page invitation-page">
    <div class="page-title-row">
      <div>
        <h1>我的组队邀请</h1>
        <p>本人收到、发起或当前作为队长管理的私有记录。邀请不占席位。</p>
      </div>
      <ElButton :disabled="loading" @click="reload">刷新邀请记录</ElButton>
    </div>
    <form
      class="invitation-filters team-request-filters"
      @submit.prevent="navigate(1, draftStatus, draftDirection)"
    >
      <fieldset :disabled="loading || session.loading || !session.user">
        <legend>筛选本人可访问的邀请</legend>
        <label for="invitation-status">邀请记录范围</label>
        <select id="invitation-status" v-model="draftStatus">
          <option v-for="(label, value) in requestStatuses" :key="value" :value="value">
            {{ label }}
          </option>
        </select>
        <label for="invitation-direction">邀请方向</label>
        <select id="invitation-direction" v-model="draftDirection">
          <option v-for="(label, value) in invitationDirections" :key="value" :value="value">
            {{ label }}
          </option>
        </select>
        <ElButton type="primary" native-type="submit">应用筛选</ElButton>
        <ElButton @click="reset">重置条件</ElButton>
      </fieldset>
      <p>截止已过的待处理邀请不能接受，但不会自动结案；仍可按原规则拒绝或撤回。</p>
      <p>方向分类可能重叠，数量不能相加。当前管理按现任队长判断；筛选不改变处理邀请的权限。</p>
    </form>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="retry"
      ><section class="form-card membership-content">
        <p v-if="applied">
          已应用：{{ requestStatuses[applied.status] }} ·
          {{ invitationDirections[applied.direction] }}
        </p>
        <RouterLink to="/account/invitation-settings">管理邀请接收设置</RouterLink
        ><template v-if="!data?.items.length"
          ><h2>
            {{
              applied?.status !== 'ALL' || applied?.direction !== 'ALL' || page > 1
                ? '没有符合条件的邀请'
                : '本页没有组队邀请'
            }}
          </h2>
          <p>可查看接收设置，或由当前队长在团队详情发出邀请。</p></template
        >
        <ol v-else class="membership-list">
          <li v-for="item in data.items" :key="item.id">
            <h2>
              <RouterLink :to="`/account/team-invitations/${item.id}`"
                >团队 #{{ item.teamId }} · {{ invitationLabel(item.state) }}</RouterLink
              >
            </h2>
            <p>
              {{
                item.targetUserId === session.user?.id
                  ? '本人收到'
                  : item.inviterId === session.user?.id
                    ? '本人发起'
                    : '当前队长管理'
              }}
              · 截止 {{ formatTime(item.expiresAt)
              }}<span v-if="item.deadlinePassed && item.state === 'PENDING'">
                · 已到期，不能接受</span
              >
            </p>
          </li>
        </ol>
        <div v-if="data && (data.page > 1 || data.total > data.size)" class="submission-pagination">
          <ElButton
            :disabled="page <= 1 || loading"
            @click="navigate(page - 1, applied?.status ?? 'ALL')"
            >上一页</ElButton
          ><span>第{{ data.page }}页 · 共{{ data.total }}条</span
          ><ElButton
            :disabled="page * data.size >= data.total || loading"
            @click="navigate(page + 1, applied?.status ?? 'ALL')"
            >下一页</ElButton
          >
        </div>
      </section></ReadState
    >
  </div>
</template>
