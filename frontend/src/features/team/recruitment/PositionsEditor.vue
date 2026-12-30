<script setup lang="ts">
import { positionMemberCount, type PositionForm } from './form'
import type { RecruitmentDraft } from './api'
import type { SkillOption } from '../../user/matching-profile/types'
import SkillRequirements from './SkillRequirements.vue'
const model = defineModel<PositionForm[]>({ required: true })
const captain = defineModel<string>('captain', { required: true })
const omitted = defineModel<PositionForm[]>('omitted', { default: () => [] })
const props = defineProps<{
  skills: SkillOption[]
  protectedCode: string | null
  fixedCaptain?: boolean
  baselinePositions: RecruitmentDraft['positions']
}>()
const occupied = (code: string) => positionMemberCount(props.baselinePositions, code)
const isNew = (code: string) => !props.baselinePositions.some((p) => p.code === code)
function add() {
  model.value.push({
    code: 'P_' + globalThis.crypto.randomUUID().replaceAll('-', ''),
    title: '',
    targetCount: 1,
    requirementsText: '',
    skills: [],
  })
}
function remove(index: number) {
  const position = model.value[index]
  if (!position || props.protectedCode === position.code || occupied(position.code) !== 0) return
  const removed = model.value.splice(index, 1)[0]
  if (removed && !isNew(removed.code)) omitted.value.push(removed)
  if (removed?.code === captain.value) captain.value = ''
}
function restore(index: number) {
  const position = omitted.value[index]
  if (!position || model.value.length >= 20 || model.value.some((p) => p.code === position.code))
    return
  model.value.push(position)
  omitted.value.splice(index, 1)
}
</script>
<template>
  <section class="positions-editor">
    <h2>岗位安排</h2>
    <p>岗位目标人数总和应等于团队容量，包含队长。有有效成员的岗位不能停用。</p>
    <p>
      停用只修改本页工作稿，保存后仍可恢复原岗位；复审通过后才正式退役，原编码不能再用。人数请自行核对，不会自动分配或调整。
    </p>
    <p id="position-occupancy-policy">
      占用数对应上方已读取的团队版本，包含队长，不含待处理申请或邀请。读取后可能变化，保存时仍由服务器重新核对，不代表官方报名人数。
    </p>
    <fieldset v-for="(position, index) in model" :key="position.code" class="position-editor">
      <legend>岗位 {{ index + 1 }}</legend>
      <p v-if="isNew(position.code)" :id="`${position.code}-occupancy`" class="position-occupancy">
        新增岗位，尚未分配成员。
      </p>
      <p
        v-else-if="occupied(position.code) !== null"
        :id="`${position.code}-occupancy`"
        class="position-occupancy"
      >
        读取时已占 {{ occupied(position.code) }} 人
      </p>
      <p v-else :id="`${position.code}-occupancy`" class="position-occupancy" role="status">
        岗位占用信息未能读取，请重新读取草稿；不能按零人处理。
      </p>
      <p
        v-if="
          occupied(position.code) !== null && position.targetCount < (occupied(position.code) ?? 0)
        "
        role="status"
      >
        目标人数不足，请至少设置 {{ occupied(position.code) }} 人；现有成员不会自动离队。
      </p>
      <label :for="`${position.code}-title`">岗位名称</label
      ><input :id="`${position.code}-title`" v-model="position.title" maxlength="100" required />
      <label :for="`${position.code}-target`">岗位目标人数（含已占席位）</label
      ><input
        :id="`${position.code}-target`"
        v-model.number="position.targetCount"
        type="number"
        :min="Math.max(1, occupied(position.code) ?? 1)"
        :aria-describedby="`${position.code}-occupancy position-occupancy-policy`"
        max="100"
        step="1"
        required
      />
      <label :for="`${position.code}-requirements`">岗位要求</label
      ><textarea
        :id="`${position.code}-requirements`"
        v-model="position.requirementsText"
        maxlength="1000"
        rows="3"
      />
      <label class="team-confirm"
        ><input
          v-model="captain"
          type="radio"
          :value="position.code"
          :disabled="fixedCaptain && protectedCode !== position.code"
          name="captain-position"
        />这是队长的主岗位</label
      >
      <SkillRequirements v-model="position.skills" :options="skills" :prefix="position.code" />
      <button
        type="button"
        class="text-link"
        :disabled="protectedCode === position.code || occupied(position.code) !== 0"
        @click="remove(index)"
      >
        {{ isNew(position.code) ? '移除新增岗位' : '从工作稿停用' }}
      </button>
    </fieldset>
    <section v-if="omitted.length" class="omitted-positions" aria-labelledby="omitted-heading">
      <h3 id="omitted-heading">已从工作稿停用，可恢复</h3>
      <p>
        保存不改变旧公开快照。提交复审后暂停公开及新入队；新审核通过才正式退役，撤回或驳回不会退役。
      </p>
      <p>若旧招募在此期间接纳成员到停用岗位，须先恢复原岗再提交复审。正式退役岗位不列在此处。</p>
      <ul>
        <li v-for="(position, index) in omitted" :key="position.code">
          <p>
            <strong>{{ position.title }}</strong> · 编码 {{ position.code }} · 目标
            {{ position.targetCount }} 人 · 读取时已占 {{ occupied(position.code) ?? '未知' }} 人
          </p>
          <p v-if="occupied(position.code) === null" role="status">
            占用信息异常，请重新读取，不能按零人处理。
          </p>
          <p v-else-if="(occupied(position.code) ?? 0) > 0" role="status">
            此岗位已有有效成员，请先恢复原岗；现有成员和历史保留。
          </p>
          <button
            type="button"
            class="text-link"
            :disabled="model.length >= 20"
            :aria-label="`恢复岗位 ${position.title}`"
            @click="restore(index)"
          >
            恢复原岗位
          </button>
        </li>
      </ul>
      <p v-if="model.length >= 20" role="status">工作稿已有20个岗位，请先核对岗位数量后再恢复。</p>
    </section>
    <button type="button" class="text-link" :disabled="model.length >= 20" @click="add">
      添加岗位
    </button>
  </section>
</template>
