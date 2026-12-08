<script setup lang="ts">
import { computed } from 'vue'
import { formatFieldValue, getFieldLabel, shouldDisplayField } from '@/utils/fieldDisplay'

const props = defineProps<{
  value: unknown
  field?: string
}>()

type BusinessRecord = Record<string, unknown>

const isRecord = computed(() => Boolean(props.value) && !Array.isArray(props.value) && typeof props.value === 'object')
const isRecordList = computed(
  () => Array.isArray(props.value) && props.value.length > 0 && props.value.every((item) => item && typeof item === 'object' && !Array.isArray(item))
)
const recordList = computed(() => isRecordList.value ? props.value as BusinessRecord[] : [])
const simpleList = computed(() => Array.isArray(props.value) ? props.value : [])
const objectFields = computed(() => {
  if (!isRecord.value) {
    return []
  }

  return Object.entries(props.value as BusinessRecord).filter(([key]) => shouldDisplayField(key))
})
const tableColumns = computed(() => {
  if (!isRecordList.value) {
    return []
  }

  return Array.from(
    new Set(recordList.value.flatMap((item) => Object.keys(item).filter(shouldDisplayField)))
  ).slice(0, 8)
})
</script>

<template>
  <el-table v-if="isRecordList && tableColumns.length" :data="recordList" border class="nested-table">
    <el-table-column
      v-for="column in tableColumns"
      :key="column"
      :prop="column"
      :label="getFieldLabel(column)"
      min-width="120"
    >
      <template #default="{ row }">
        <BusinessValueDisplay :value="row[column]" :field="column" />
      </template>
    </el-table-column>
  </el-table>
  <el-empty
    v-else-if="(isRecordList && !tableColumns.length) || (isRecord && !objectFields.length) || (Array.isArray(value) && !simpleList.length)"
    description="暂无可展示信息"
    :image-size="64"
  />
  <el-descriptions v-else-if="isRecord" :column="1" border>
    <el-descriptions-item v-for="[key, childValue] in objectFields" :key="key" :label="getFieldLabel(key)">
      <BusinessValueDisplay :value="childValue" :field="key" />
    </el-descriptions-item>
  </el-descriptions>
  <ul v-else-if="Array.isArray(value)" class="value-list">
    <li v-for="(item, index) in simpleList" :key="index">
      <BusinessValueDisplay :value="item" :field="field" />
    </li>
  </ul>
  <span v-else>{{ formatFieldValue(value, field) }}</span>
</template>

<style scoped>
.nested-table {
  width: 100%;
}

.value-list {
  margin: 0;
  padding-left: 20px;
}

.value-list li + li {
  margin-top: 6px;
}
</style>
