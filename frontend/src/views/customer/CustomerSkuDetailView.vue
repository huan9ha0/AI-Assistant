<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, Plus } from '@element-plus/icons-vue'
import { customerSkuApi, type CustomerSku } from '@/api/customer'
import { formatFieldValue } from '@/utils/fieldDisplay'

const route = useRoute()
const router = useRouter()
const loading = ref(false)
const detail = ref<CustomerSku | null>(null)

const fields: Array<[keyof CustomerSku, string]> = [
  ['productName', '商品名称'],
  ['skuCode', 'SKU 编码'],
  ['skuName', 'SKU 名称'],
  ['spec', '规格'],
  ['unit', '单位'],
  ['salesPrice', '参考销售价']
]

async function loadDetail() {
  loading.value = true

  try {
    detail.value = await customerSkuApi.detail(String(route.params.id))
  } finally {
    loading.value = false
  }
}

function openCreateQuote() {
  router.push({
    path: '/customer/quote/create',
    query: { skuId: String(route.params.id) }
  })
}

onMounted(loadDetail)
</script>

<template>
  <div v-loading="loading" class="page narrow-page">
    <div class="page-header">
      <div>
        <h1>商品详情</h1>
        <p>查看 SKU 的基础信息并发起报价请求。</p>
      </div>
      <div class="page-actions">
        <el-button :icon="ArrowLeft" @click="$router.back()">返回</el-button>
        <el-button type="primary" :icon="Plus" @click="openCreateQuote">创建报价</el-button>
      </div>
    </div>

    <el-card shadow="never" class="section-card">
      <el-empty v-if="!detail" description="暂无商品信息" />
      <el-descriptions v-else :column="1" border>
        <el-descriptions-item v-for="[field, label] in fields" :key="field" :label="label">
          {{ formatFieldValue(detail[field], field) }}
        </el-descriptions-item>
      </el-descriptions>
    </el-card>
  </div>
</template>
