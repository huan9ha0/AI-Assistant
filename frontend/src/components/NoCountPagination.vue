<script setup lang="ts">
import { computed } from 'vue'

const props = withDefaults(
  defineProps<{
    current: number
    size: number
    hasMore: boolean
    loading: boolean
    pageSizes?: number[]
  }>(),
  { pageSizes: () => [10, 20, 50, 100] }
)

const canNext = computed(() => props.hasMore && props.current * props.size <= 10000)
const reachesOffsetLimit = computed(() => props.hasMore && !canNext.value)

const emit = defineEmits<{
  pageChange: [page: number]
  sizeChange: [size: number]
}>()
</script>

<template>
  <div class="no-count-pagination">
    <el-button :disabled="loading || current <= 1" @click="emit('pageChange', current - 1)">上一页</el-button>
    <span>第 {{ current }} 页</span>
    <el-button :disabled="loading || !canNext" @click="emit('pageChange', current + 1)">下一页</el-button>
    <el-select :model-value="size" :disabled="loading" class="page-size-select" @update:model-value="emit('sizeChange', Number($event))">
      <el-option v-for="item in pageSizes" :key="item" :value="item" :label="`${item} 条/页`" />
    </el-select>
    <span v-if="reachesOffsetLimit" class="offset-limit-tip">请缩小筛选范围后继续查询</span>
  </div>
</template>

<style scoped>
.no-count-pagination {
  display: flex;
  align-items: center;
  gap: 8px;
}

.page-size-select {
  width: 120px;
}

.offset-limit-tip {
  color: #909399;
  font-size: 13px;
}
</style>
