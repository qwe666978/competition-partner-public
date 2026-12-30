<script setup lang="ts">
import { esportsEnabled } from '../../release/features'
import { computed } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElButton } from 'element-plus'
import { context, readPreview, statuses } from './api'
import { usePageRead } from '../../competition/moderation/usePageRead'
import ReadState from '../../competition/moderation/ReadState.vue'
import { formatTime } from '../../competition/moderation/actionKeys'
import '../team.css'
import './preview.css'
const route = useRoute(),
  id = computed(() => String(route.params.id ?? ''))
const key = () => JSON.stringify([route.params.id, route.params.code, route.query])
const { session, data, loading, error, status, reload, retry } = usePageRead(
  () => readPreview(context(route.params.id, route.params.code, route.query)),
  { private: true, key },
)
const detail = computed(() =>
  /^[1-9][0-9]{0,18}$/.test(id.value) ? `/teams/${encodeURIComponent(id.value)}` : '/teams',
)
</script>
<template>
  <div class="page-container account-page moderation-page matching-preview-page">
    <div class="breadcrumb">
      <RouterLink to="/teams">寻找队伍</RouterLink><span>/</span><span>单岗位匹配预览</span>
    </div>
    <div class="page-title-row">
      <div>
        <h1>单岗位匹配预览</h1>
        <p>仅核对当前账号与已审岗位的部分条件，不代表入队或官方报名成功。</p>
      </div>
      <ElButton v-if="session.user" :disabled="loading" @click="reload">重新读取预览</ElButton>
    </div>
    <ReadState
      :loading="loading || session.loading"
      :error="error || session.error"
      :status="status"
      :login="!session.user && !session.error"
      @retry="retry"
    >
      <section
        v-if="data"
        class="form-card team-content preview-result"
        aria-label="当前岗位预览结果"
        aria-live="polite"
      >
        <h2>{{ statuses[data.status] }}</h2>
        <p>{{ data.message }}</p>
        <dl>
          <dt>岗位编码</dt>
          <dd>{{ data.positionCode }}</dd>
          <dt>已审招募版本</dt>
          <dd>{{ data.recruitmentVersion }}</dd>
          <dt>核对时间</dt>
          <dd>{{ formatTime(data.evaluatedAt) }}</dd>
        </dl>
        <p>
          当前没有匹配总分、成功率或候选排序；未显示分数不等于0分。请到合作岗位推荐查看经授权的分项与排序。
        </p>
        <p>
          预览不占席位，不会发送申请或邀请。需要申请时，请返回招募详情按原流程操作，服务器会再次核对。
        </p>
      </section>
    </ReadState>
    <p v-if="status === 404" role="status">
      该岗位当前无法预览。请重新读取公开招募，不根据此提示推断他人的私有状态。
    </p>
    <p v-if="status === 429" role="status">
      读取过于频繁，请等待约60秒后手动重试；页面不会自动重试。
    </p>
    <nav class="preview-links" aria-label="预览相关入口">
      <RouterLink v-if="detail !== '/teams'" :to="detail">返回招募详情</RouterLink>
      <RouterLink v-if="session.user" to="/account/matching-setup">匹配资料与授权</RouterLink>
      <RouterLink v-if="session.user" to="/account/recommendations">查看岗位推荐</RouterLink>
    </nav>
    <p v-if="session.user" class="preview-privacy-note">
      填写资料不会自动允许匹配使用。体育<template v-if="esportsEnabled">和电竞</template
      >各项资料单独授权。修改后需返回重新读取预览。
      <template v-if="esportsEnabled"
        >区服仅在游戏及平台条件均相符后核对，不推断跨平台互通。</template
      >
      仅本人可核对，不会向他人公开私人选择，也不会读取队友资料。
    </p>
  </div>
</template>
