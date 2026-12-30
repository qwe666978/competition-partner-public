<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { ElButton } from 'element-plus'
import { ApiError } from '../../api/http'
import { partnersApi } from './partners-api'
import { usePageRead } from '../competition/moderation/usePageRead'
import ReadState from '../competition/moderation/ReadState.vue'
import '../team/team.css'
const route = useRoute(),
  router = useRouter(),
  team = computed(() => String(route.params.id ?? ''))
const page = computed(() =>
  typeof route.query.page === 'string' && /^[1-9][0-9]*$/.test(route.query.page)
    ? Number(route.query.page)
    : route.query.page === undefined
      ? 1
      : NaN,
)
const { session, data, loading, error, status, reload, retry } = usePageRead(
  async () => {
    if (Object.keys(route.query).some((k) => k !== 'page'))
      throw new ApiError(400, { code: 'INVALID_REQUEST', message: '合作对象链接或分页不正确。' })
    return partnersApi.list(team.value, page.value)
  },
  { private: true, key: () => `${team.value}:${JSON.stringify(route.query)}` },
)
function go(next: number) {
  if (!loading.value)
    void router.push({ path: route.path, query: next === 1 ? {} : { page: String(next) } })
}
</script>
<template>
  <div class="page-container account-page moderation-page">
    <div class="page-title-row">
      <div>
        <h1>团队 #{{ team }} 的合作对象</h1>
        <p>只列出与本人有过正时长成员交集的对象，同一人重新入队只列一次。</p>
      </div>
      <ElButton :disabled="loading" @click="reload">重新读取合作对象</ElButton>
    </div>
    <p>
      列表只显示站内编号，不读取对方当前昵称、联系方式或离队原因。出现于此不代表已满168小时，也不代表能评分。
    </p>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="session.user ? reload() : retry()"
    >
      <section v-if="data" class="form-card">
        <h2>合作对象 · 共 {{ data.total }} 人</h2>
        <p v-if="!data.items.length">
          当前页没有可展示的合作对象。空列表不表示本人没有其他团队经历。
        </p>
        <table v-else class="draft-table">
          <caption>
            本团队当前或历史共同成员
          </caption>
          <thead>
            <tr>
              <th scope="col">站内对象</th>
              <th scope="col">合作窗口</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in data.items" :key="item.userId">
              <td>合作对象 #{{ item.userId }}</td>
              <td>
                <RouterLink
                  :to="`/account/teams/${team}/cooperation-windows/${item.userId}`"
                  :aria-label="`查看对象${item.userId}的合作窗口`"
                  >查看合作窗口</RouterLink
                >
              </td>
            </tr>
          </tbody>
        </table>
        <div class="submission-pagination">
          <ElButton :disabled="loading || page <= 1" @click="go(page - 1)">上一页</ElButton
          ><span>第 {{ data.page }} 页 · 共 {{ data.total }} 人</span
          ><ElButton :disabled="loading || page * data.size >= data.total" @click="go(page + 1)"
            >下一页</ElButton
          >
        </div>
      </section>
    </ReadState>
    <p>
      <RouterLink to="/account/team-memberships" class="text-link">返回我的成员关系</RouterLink>
    </p>
  </div>
</template>
