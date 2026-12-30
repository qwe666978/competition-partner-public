<script setup lang="ts">
import { ElButton } from 'element-plus'
defineProps<{ levels: { key: number; code: string; name: string }[] }>()
const emit = defineEmits<{
  add: []
  remove: [index: number]
  move: [index: number, step: number]
}>()
</script>
<template>
  <section aria-labelledby="scale-levels-heading" class="scale-definition">
    <h3 id="scale-levels-heading">等级顺序</h3>
    <p id="scale-order-help">
      按已核对的量表顺序填写2～20项。保存后编码、名称和顺序固定；调整须创建新版。
    </p>
    <ol aria-describedby="scale-order-help">
      <li v-for="(level, i) in levels" :key="level.key">
        <div class="scale-level-fields">
          <div>
            <label :for="`scale-level-code-${level.key}`">第{{ i + 1 }}项编码</label
            ><input
              :id="`scale-level-code-${level.key}`"
              v-model="level.code"
              data-level-code
              maxlength="40"
              autocomplete="off"
              required
            />
          </div>
          <div>
            <label :for="`scale-level-name-${level.key}`">第{{ i + 1 }}项名称</label
            ><input
              :id="`scale-level-name-${level.key}`"
              v-model="level.name"
              data-level-name
              maxlength="60"
              required
            />
          </div>
        </div>
        <div class="scale-order-actions">
          <ElButton
            :disabled="i === 0"
            :aria-label="`上移第${i + 1}项`"
            @click="emit('move', i, -1)"
            >上移</ElButton
          >
          <ElButton
            :disabled="i === levels.length - 1"
            :aria-label="`下移第${i + 1}项`"
            @click="emit('move', i, 1)"
            >下移</ElButton
          >
          <ElButton
            :disabled="levels.length <= 2"
            :aria-label="`移除第${i + 1}项`"
            @click="emit('remove', i)"
            >移除</ElButton
          >
        </div>
      </li>
    </ol>
    <ElButton :disabled="levels.length >= 20" @click="emit('add')">添加等级</ElButton>
    <span class="scale-count">已填写{{ levels.length }}项，最多20项</span>
  </section>
</template>
