<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Plus, Refresh, Search, View } from '@element-plus/icons-vue'
import { customerSkuApi, type CustomerSku } from '@/api/customer'
import NoCountPagination from '@/components/NoCountPagination.vue'
import { formatFieldValue } from '@/utils/fieldDisplay'

const router = useRouter()
const loading = ref(false)
const records = ref<CustomerSku[]>([])
const hasMore = ref(false)
let requestVersion = 0

const query = reactive({
  keyword: '',
  page: 1,
  pageSize: 20
})

async function loadData() {
  const version = ++requestVersion
  loading.value = true

  try {
    const data = await customerSkuApi.page(query)
    if (version !== requestVersion) return true
    records.value = data.records || []
    hasMore.value = data.hasMore
    return true
  } catch {
    if (version !== requestVersion) return true
    if (version === requestVersion) {
      records.value = []
      hasMore.value = false
    }
    return false
  } finally {
    if (version === requestVersion) loading.value = false
  }
}

async function changePage(page: number) {
  const previous = query.page
  query.page = page
  if (!await loadData()) query.page = previous
}

async function changePageSize(size: number) {
  const previous = query.pageSize
  query.page = 1
  query.pageSize = size
  if (!await loadData()) query.pageSize = previous
}

function search() {
  query.page = 1
  loadData()
}

function resetSearch() {
  query.keyword = ''
  query.page = 1
  loadData()
}

function openCreateQuote(sku?: CustomerSku) {
  router.push({
    path: '/customer/quote/create',
    query: sku?.id ? { skuId: sku.id } : undefined
  })
}

function openDetail(row: CustomerSku) {
  router.push(`/customer/skus/${row.id}`)
}

onMounted(loadData)
</script>

<template>
  <div class="page">
    <div class="page-header">
      <div>
        <h1>商品列表</h1>
        <p>查看可报价的 SKU 信息，选择商品后可以直接创建报价请求。</p>
      </div>
      <div class="page-actions">
        <el-button type="primary" :icon="Plus" @click="openCreateQuote()">创建报价</el-button>
      </div>
    </div>

    <el-card shadow="never" class="section-card">
      <el-form :inline="true" :model="query" class="search-form" @submit.prevent>
        <el-form-item label="关键词">
          <el-input
            v-model="query.keyword"
            clearable
            placeholder="SKU 编码、SKU 名称、商品名称"
            @keyup.enter="search"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="search">查询</el-button>
          <el-button :icon="Refresh" @click="resetSearch">重置</el-button>
        </el-form-item>
      </el-form>

      <el-table v-loading="loading" :data="records" border>
        <el-table-column prop="productName" label="商品名称" min-width="150" />
        <el-table-column prop="skuCode" label="SKU 编码" min-width="160" />
        <el-table-column prop="skuName" label="SKU 名称" min-width="150" />
        <el-table-column prop="spec" label="规格" min-width="150" />
        <el-table-column prop="unit" label="单位" width="100" />
        <el-table-column prop="salesPrice" label="参考销售价" min-width="130">
          <template #default="{ row }">{{ formatFieldValue(row.salesPrice, 'salesPrice') }}</template>
        </el-table-column>
        <el-table-column label="操作" fixed="right" width="210">
          <template #default="{ row }">
            <el-button link type="primary" :icon="View" @click="openDetail(row)">查看详情</el-button>
            <el-button link type="primary" :icon="Plus" @click="openCreateQuote(row)">创建报价</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pagination-row">
        <NoCountPagination :current="query.page" :size="query.pageSize" :has-more="hasMore" :loading="loading" :page-sizes="[10, 20, 50]" @page-change="changePage" @size-change="changePageSize" />
      </div>
    </el-card>
  </div>
</template>
