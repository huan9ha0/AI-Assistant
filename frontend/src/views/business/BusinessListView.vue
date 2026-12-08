<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { Refresh, Search } from '@element-plus/icons-vue'
import { businessApi, type GenericRecord } from '@/api/business'
import { formatFieldValue, getDisplayColumns, getFieldLabel, shouldDisplayField } from '@/utils/fieldDisplay'
import NoCountPagination from '@/components/NoCountPagination.vue'
import BusinessValueDisplay from '@/components/BusinessValueDisplay.vue'

const route = useRoute()
const loading = ref(false)
const detailLoading = ref(false)
const detailVisible = ref(false)
const records = ref<GenericRecord[]>([])
const detailRecord = ref<GenericRecord | null>(null)
const hasMore = ref(false)

const query = reactive({
  keyword: '',
  page: 1,
  pageSize: 20
})

const config = computed(() => route.meta.businessConfig)
const columns = computed(() => {
  const first = records.value[0]

  if (!first) {
    return []
  }

  return getDisplayColumns(first)
})

const detailFields = computed(() => {
  if (!detailRecord.value) {
    return []
  }

  return Object.entries(detailRecord.value).filter(([key]) => shouldDisplayField(key))
})

async function loadData(): Promise<boolean> {
  if (!config.value?.listUrl) {
    return false
  }

  const listUrl = config.value.listUrl
  loading.value = true

  try {
    const data = await businessApi.page(listUrl, query)

    if (Array.isArray(data)) {
      records.value = data as GenericRecord[]
      hasMore.value = false
      return true
    }

    records.value = data.records || []
    hasMore.value = data.hasMore
    return true
  } catch {
    records.value = []
    hasMore.value = false
    return false
  } finally {
    loading.value = false
  }
}

async function changePage(page: number) {
  const previous = Number(query.page)
  query.page = page
  if (!await loadData()) query.page = previous
}

async function changePageSize(size: number) {
  const previous = Number(query.pageSize)
  query.page = 1
  query.pageSize = size
  if (!await loadData()) query.pageSize = previous
}

function search() {
  query.page = 1
  loadData()
}

async function showDetail(row: GenericRecord) {
  detailVisible.value = true
  detailRecord.value = row

  if (!config.value?.listUrl || !row.id) {
    return
  }

  detailLoading.value = true

  try {
    detailRecord.value = await businessApi.detail(`${config.value.listUrl}/${row.id}`)
  } catch {
    detailRecord.value = row
  } finally {
    detailLoading.value = false
  }
}

watch(
  () => route.path,
  () => {
    query.keyword = ''
    query.page = 1
    records.value = []
    hasMore.value = false
    loadData()
  }
)

onMounted(loadData)
</script>

<template>
  <div class="page">
    <div class="page-header">
      <div>
        <h1>{{ config?.title }}</h1>
        <p>{{ config?.description }}</p>
      </div>
      <div class="page-actions">
        <el-button v-for="action in config?.actions?.slice(0, 1)" :key="action" type="primary">
          {{ action }}
        </el-button>
      </div>
    </div>

    <el-card shadow="never" class="section-card">
      <div class="toolbar">
        <el-input
          v-model="query.keyword"
          placeholder="输入关键词搜索"
          clearable
          class="search-input"
          @keyup.enter="search"
          @clear="search"
        />
        <el-button type="primary" :icon="Search" @click="search">搜索</el-button>
      </div>

      <el-table v-loading="loading" :data="records" border class="data-table">
        <el-table-column
          v-for="column in columns"
          :key="column"
          :prop="column"
          :label="getFieldLabel(column)"
          min-width="140"
        >
          <template #default="{ row }">
            {{ formatFieldValue(row[column], column) }}
          </template>
        </el-table-column>
        <el-table-column v-if="columns.length" label="操作" fixed="right" width="220">
          <template #default="{ row }">
            <el-button
              v-for="action in config?.actions?.slice(1, 4)"
              :key="action"
              link
              type="primary"
              @click="action.includes('详情') ? showDetail(row) : undefined"
            >
              {{ action }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-empty v-if="!loading && records.length === 0" description="暂无数据，或后端服务尚未启动" />

      <div class="pagination-row">
        <NoCountPagination :current="Number(query.page)" :size="Number(query.pageSize)" :has-more="hasMore" :loading="loading" @page-change="changePage" @size-change="changePageSize" />
      </div>
    </el-card>

    <el-drawer v-model="detailVisible" title="详情" size="520px">
      <div v-loading="detailLoading">
        <el-descriptions v-if="detailFields.length" :column="1" border>
          <el-descriptions-item v-for="[key, value] in detailFields" :key="key" :label="getFieldLabel(key)">
            <BusinessValueDisplay :value="value" :field="key" />
          </el-descriptions-item>
        </el-descriptions>
        <el-empty v-else description="暂无详情数据" />
      </div>
    </el-drawer>
  </div>
</template>
