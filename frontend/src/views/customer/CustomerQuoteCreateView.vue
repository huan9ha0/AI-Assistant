<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { Delete, Plus, Search } from '@element-plus/icons-vue'
import { customerSkuApi, type CustomerSku } from '@/api/customer'
import { createIdempotencyKey } from '@/api/idempotency'
import { salesOrderApi, type SalesOrderItemForm } from '@/api/sales'

interface QuoteItem extends SalesOrderItemForm {
  sku?: CustomerSku
}

const route = useRoute()
const router = useRouter()
const formRef = ref<FormInstance>()
const saving = ref(false)
const optionLoading = ref(false)
const skuOptions = ref<CustomerSku[]>([])
const idempotencyKey = ref<string>()

const form = reactive({
  remark: '',
  items: [] as QuoteItem[]
})

const rules = computed<FormRules>(() => ({
  items: [{ required: true, message: '请至少添加一条商品明细', trigger: 'change' }]
}))

async function searchSkus(keyword: string) {
  if (!keyword) {
    skuOptions.value = []
    return
  }

  optionLoading.value = true
  try {
    const data = await customerSkuApi.page({ keyword, page: 1, pageSize: 10 })
    skuOptions.value = data.records || []
  } finally {
    optionLoading.value = false
  }
}

function hasSku(skuId: string | number) {
  return form.items.some((item) => String(item.skuId) === String(skuId))
}

function addSku(sku: CustomerSku) {
  if (hasSku(sku.id)) {
    ElMessage.warning('该 SKU 已在报价明细中')
    return
  }

  form.items.push({
    skuId: sku.id,
    sku,
    quantity: undefined,
    unitPrice: sku.salesPrice ? Number(sku.salesPrice) : undefined,
    remark: ''
  })
}

function handleSkuSelect(skuId: string | number) {
  const sku = skuOptions.value.find((item) => String(item.id) === String(skuId))

  if (sku) {
    addSku(sku)
  }
}

function removeItem(index: number) {
  form.items.splice(index, 1)
}

function buildSubmitItems() {
  return form.items.map((item) => ({
    skuId: item.skuId,
    quantity: item.quantity,
    unitPrice: item.unitPrice,
    remark: item.remark
  }))
}

async function submit() {
  await formRef.value?.validate()

  if (!form.items.length) {
    ElMessage.warning('请至少添加一条商品明细')
    return
  }

  const duplicateCount = new Set(form.items.map((item) => String(item.skuId))).size
  if (duplicateCount !== form.items.length) {
    ElMessage.warning('报价明细中不能重复选择 SKU')
    return
  }

  const invalidItem = form.items.find((item) => !item.skuId || !item.quantity || item.quantity <= 0 || !item.unitPrice || item.unitPrice <= 0)
  if (invalidItem) {
    ElMessage.warning('请填写每行商品的数量和请求报价，且必须大于 0')
    return
  }

  saving.value = true
  try {
    await salesOrderApi.create({
      remark: form.remark,
      items: buildSubmitItems()
    }, idempotencyKey.value ||= createIdempotencyKey())
    idempotencyKey.value = undefined
    ElMessage.success('报价请求已提交')
    router.replace('/customer/quotations')
  } finally {
    saving.value = false
  }
}

async function initSkuFromRoute() {
  const skuId = route.query.skuId

  if (!skuId) {
    return
  }

  const sku = await customerSkuApi.detail(String(skuId))
  addSku(sku)
}

onMounted(initSkuFromRoute)
</script>

<template>
  <div class="page">
    <div class="page-header">
      <div>
        <h1>创建报价</h1>
        <p>选择需要购买的 SKU，填写数量、请求报价和备注后提交给销售人员处理。</p>
      </div>
    </div>

    <el-card shadow="never" class="section-card">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="96px">
        <el-form-item label="选择商品">
          <el-select
            filterable
            remote
            clearable
            reserve-keyword
            :remote-method="searchSkus"
            :loading="optionLoading"
            placeholder="输入 SKU 编码、SKU 名称或商品名称"
            class="full-select"
            @change="handleSkuSelect"
          >
            <el-option
              v-for="sku in skuOptions"
              :key="sku.id"
              :label="`${sku.skuName || '-'} / ${sku.spec || '-'} / ${sku.productName || '-'}`"
              :value="sku.id"
            >
              <span>{{ sku.skuName }}</span>
              <span class="option-meta">{{ sku.productName }} {{ sku.spec }} {{ sku.unit }}</span>
            </el-option>
          </el-select>
        </el-form-item>

        <el-form-item label="报价明细" prop="items">
          <el-table :data="form.items" border class="full-table">
            <el-table-column label="SKU 信息" min-width="260">
              <template #default="{ row }">
                <div class="sku-title">{{ row.sku?.skuName || '-' }}</div>
                <div class="sku-meta">{{ row.sku?.skuCode || '-' }} / {{ row.sku?.productName || '-' }} / {{ row.sku?.spec || '-' }}</div>
              </template>
            </el-table-column>
            <el-table-column label="单位" width="90">
              <template #default="{ row }">{{ row.sku?.unit || '-' }}</template>
            </el-table-column>
            <el-table-column label="数量" min-width="150">
              <template #default="{ row }">
                <el-input-number v-model="row.quantity" :min="0.01" :precision="2" :step="1" controls-position="right" />
              </template>
            </el-table-column>
            <el-table-column label="请求报价" min-width="160">
              <template #default="{ row }">
                <el-input-number v-model="row.unitPrice" :min="0.01" :precision="2" :step="10" controls-position="right" />
              </template>
            </el-table-column>
            <el-table-column label="备注" min-width="180">
              <template #default="{ row }">
                <el-input v-model="row.remark" placeholder="填写单行备注" />
              </template>
            </el-table-column>
            <el-table-column label="操作" width="90">
              <template #default="{ $index }">
                <el-button link type="danger" :icon="Delete" @click="removeItem($index)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-form-item>

        <el-form-item label="整体备注">
          <el-input v-model="form.remark" type="textarea" :rows="3" placeholder="填写本次报价请求的整体说明" />
        </el-form-item>

        <el-form-item>
          <el-button type="primary" :loading="saving" :icon="Plus" @click="submit">提交报价</el-button>
          <el-button :icon="Search" @click="$router.push('/customer/skus')">继续选商品</el-button>
        </el-form-item>
      </el-form>
    </el-card>
  </div>
</template>
