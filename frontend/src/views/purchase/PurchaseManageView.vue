<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Delete, Edit, Plus, Refresh, Search } from '@element-plus/icons-vue'
import { productApi, skuApi, supplierApi, warehouseApi, type BaseRecord } from '@/api/baseData'
import {
  purchaseOrderApi,
  receiptNoteApi,
  settlementApi,
  type InspectionItemForm,
  type PurchaseOrderItemForm,
  type ReceiptNoteItemForm
} from '@/api/purchase'
import { createIdempotencyKey } from '@/api/idempotency'
import { formatFieldValue, getFieldLabel, shouldDisplayField } from '@/utils/fieldDisplay'
import { purchaseConfigs, type PurchaseModuleConfig, type PurchaseModuleKey } from '@/views/purchase/purchaseConfig'
import { useUserStore } from '@/stores/user'
import type { PageQuery } from '@/types/api'
import NoCountPagination from '@/components/NoCountPagination.vue'

const route = useRoute()
const userStore = useUserStore()
const loading = ref(false)
const saving = ref(false)
const detailLoading = ref(false)
const optionLoading = ref(false)
const detailVisible = ref(false)
const formVisible = ref(false)
const cancelVisible = ref(false)
const inspectVisible = ref(false)
const confirmVisible = ref(false)
const paymentVisible = ref(false)
const isEdit = ref(false)
const records = ref<BaseRecord[]>([])
const detailRecord = ref<BaseRecord | null>(null)
const currentRow = ref<BaseRecord | null>(null)
const suppliers = ref<BaseRecord[]>([])
const warehouses = ref<BaseRecord[]>([])
const skus = ref<BaseRecord[]>([])
const pendingOrders = ref<BaseRecord[]>([])
const purchaseOrders = ref<BaseRecord[]>([])
const hasMore = ref(false)
let requestVersion = 0
const formRef = ref<FormInstance>()
const orderIdempotencyKey = ref<string>()
const receiptIdempotencyKey = ref<string>()
const settlementIdempotencyKey = ref<string>()
const confirmIdempotencyKey = ref<string>()
const paymentIdempotencyKey = ref<string>()

const query = reactive<Record<string, unknown>>({
  keyword: '',
  page: 1,
  pageSize: 20
})

const orderForm = reactive({
  supplierId: undefined as string | number | undefined,
  deliveryDate: '',
  remark: '',
  items: [] as PurchaseOrderItemForm[]
})

const receiptForm = reactive({
  purchaseOrderId: undefined as string | number | undefined,
  warehouseId: undefined as string | number | undefined,
  supplierId: undefined as string | number | undefined,
  receiptType: 'PURCHASE',
  remark: '',
  items: [] as ReceiptNoteItemForm[]
})

const settlementForm = reactive({
  purchaseOrderId: undefined as string | number | undefined,
  remark: ''
})

const cancelForm = reactive({ remark: '' })
const confirmForm = reactive({ totalPaidAmount: undefined as number | undefined, remark: '' })
const paymentForm = reactive({ paymentAmount: undefined as number | undefined, paymentMethod: 'BANK_TRANSFER', remark: '' })
const inspectionItems = ref<InspectionItemForm[]>([])

const moduleKey = computed(() => route.meta.purchaseModule as PurchaseModuleKey)
const config = computed(() => purchaseConfigs[moduleKey.value] as PurchaseModuleConfig)
const isAdmin = computed(() => userStore.roleId === 1)
const detailFields = computed(() => {
  if (!detailRecord.value) {
    return []
  }

  return config.value.detailFields
    .filter((key) => shouldDisplayField(key) && Object.prototype.hasOwnProperty.call(detailRecord.value, key))
    .map((key) => [key, detailRecord.value?.[key]] as [string, unknown])
})
const detailItems = computed(() => {
  const value = detailRecord.value?.[config.value.itemField]
  return Array.isArray(value) ? (value as BaseRecord[]) : []
})
const formRules = computed<FormRules>(() => {
  if (moduleKey.value === 'orders') {
    return {
      supplierId: [{ required: true, message: '请选择供应商', trigger: 'change' }]
    }
  }

  if (moduleKey.value === 'receipts') {
    return {
      warehouseId: [{ required: true, message: '请选择入库仓库', trigger: 'change' }],
      supplierId: [{ required: true, message: '请选择供应商', trigger: 'change' }]
    }
  }

  return {
    purchaseOrderId: [{ required: true, message: '请选择采购订单', trigger: 'change' }]
  }
})

function resetQueryFields() {
  Object.keys(query).forEach((key) => delete query[key])
  query.keyword = ''
  query.page = 1
  query.pageSize = 20
}

function buildParams() {
  return Object.fromEntries(
    Object.entries(query).filter(([, value]) => value !== '' && value !== undefined && value !== null)
  ) as PageQuery
}

async function loadData() {
  const version = ++requestVersion
  loading.value = true

  try {
    const data = await config.value.api.page(buildParams())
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

function resetSearch() {
  resetQueryFields()
  loadData()
}

async function showDetail(row: BaseRecord) {
  if (!row.id) {
    return
  }

  detailVisible.value = true
  detailRecord.value = row
  detailLoading.value = true

  try {
    detailRecord.value = await config.value.api.detail(row.id)
  } finally {
    detailLoading.value = false
  }
}

function resetOrderForm() {
  orderIdempotencyKey.value = createIdempotencyKey()
  orderForm.supplierId = undefined
  orderForm.deliveryDate = ''
  orderForm.remark = ''
  orderForm.items = [{ skuId: undefined, quantity: undefined, unitPrice: undefined, remark: '' }]
}

function resetReceiptForm() {
  receiptIdempotencyKey.value = createIdempotencyKey()
  receiptForm.purchaseOrderId = undefined
  receiptForm.warehouseId = undefined
  receiptForm.supplierId = undefined
  receiptForm.receiptType = 'PURCHASE'
  receiptForm.remark = ''
  receiptForm.items = []
}

function resetSettlementForm() {
  settlementIdempotencyKey.value = createIdempotencyKey()
  settlementForm.purchaseOrderId = undefined
  settlementForm.remark = ''
}

async function openCreate() {
  isEdit.value = false
  currentRow.value = null

  if (moduleKey.value === 'orders') {
    resetOrderForm()
  } else if (moduleKey.value === 'receipts') {
    resetReceiptForm()
  } else {
    resetSettlementForm()
  }

  formVisible.value = true
}

async function openEdit(row: BaseRecord) {
  if (moduleKey.value !== 'orders' || !row.id) {
    return
  }

  isEdit.value = true
  currentRow.value = row
  formVisible.value = true
  resetOrderForm()

  const detail = await purchaseOrderApi.detail(row.id)
  currentRow.value = detail
  orderForm.supplierId = detail.supplierId as string | number
  orderForm.deliveryDate = detail.deliveryDate ? String(detail.deliveryDate) : ''
  orderForm.remark = detail.remark ? String(detail.remark) : ''
  orderForm.items = Array.isArray(detail.items)
    ? (detail.items as BaseRecord[]).map((item) => ({
        id: item.id as string | number,
        skuId: item.skuId as string | number,
        quantity: Number(item.quantity || 0),
        unitPrice: Number(item.unitPrice || 0),
        remark: item.remark ? String(item.remark) : ''
      }))
    : []
}

function addOrderItem() {
  orderForm.items.push({ skuId: undefined, quantity: undefined, unitPrice: undefined, remark: '' })
}

function removeOrderItem(index: number) {
  orderForm.items.splice(index, 1)
}

function addReceiptItem() {
  receiptForm.items.push({
    skuId: undefined,
    quantity: undefined,
    unitPrice: undefined,
    productionDate: '',
    expiryDate: '',
    remark: ''
  })
}

function removeReceiptItem(index: number) {
  receiptForm.items.splice(index, 1)
}

async function submitMainForm() {
  await formRef.value?.validate()
  saving.value = true

  try {
    if (moduleKey.value === 'orders') {
      if (!orderForm.items.length) {
        ElMessage.warning('请至少添加一条采购明细')
        return
      }

      if (isEdit.value && currentRow.value?.id) {
        await purchaseOrderApi.update(currentRow.value.id, orderForm)
        ElMessage.success('采购订单已保存')
      } else {
        await purchaseOrderApi.create(orderForm, orderIdempotencyKey.value ||= createIdempotencyKey())
        orderIdempotencyKey.value = undefined
        ElMessage.success('采购订单已创建')
      }
    } else if (moduleKey.value === 'receipts') {
      if (!receiptForm.items.length) {
        ElMessage.warning('请至少添加一条入库明细')
        return
      }

      await receiptNoteApi.create(receiptForm, receiptIdempotencyKey.value ||= createIdempotencyKey())
      receiptIdempotencyKey.value = undefined
      ElMessage.success('收货单已创建')
    } else {
      await settlementApi.create(settlementForm, settlementIdempotencyKey.value ||= createIdempotencyKey())
      settlementIdempotencyKey.value = undefined
      ElMessage.success('结算单已创建')
    }

    formVisible.value = false
    loadData()
  } finally {
    saving.value = false
  }
}

async function deleteRow(row: BaseRecord) {
  if (!row.id || !config.value.api.remove) {
    return
  }

  await ElMessageBox.confirm('确认删除这条数据吗？删除后不可恢复。', '删除确认', {
    confirmButtonText: '删除',
    cancelButtonText: '取消',
    type: 'warning'
  })

  await config.value.api.remove(row.id)
  ElMessage.success('删除成功')
  loadData()
}

function openCancel(row: BaseRecord) {
  currentRow.value = row
  cancelForm.remark = ''
  cancelVisible.value = true
}

async function submitCancel() {
  if (!currentRow.value?.id) {
    return
  }

  await purchaseOrderApi.cancel(currentRow.value.id, cancelForm.remark)
  ElMessage.success('订单已取消')
  cancelVisible.value = false
  loadData()
}

async function openInspect(row: BaseRecord) {
  if (!row.id) {
    return
  }

  currentRow.value = row
  const detail = await receiptNoteApi.detail(row.id)
  inspectionItems.value = Array.isArray(detail.items)
    ? (detail.items as BaseRecord[]).map((item) => ({
        id: item.id as string | number,
        passedQuantity: Number(item.passedQuantity || item.quantity || 0),
        failedQuantity: Number(item.failedQuantity || 0),
        inspectionRemark: item.inspectionRemark ? String(item.inspectionRemark) : ''
      }))
    : []
  inspectVisible.value = true
}

async function submitInspection() {
  if (!currentRow.value?.id) {
    return
  }

  await receiptNoteApi.inspect(currentRow.value.id, inspectionItems.value)
  ElMessage.success('验收完成')
  inspectVisible.value = false
  loadData()
}

function openConfirm(row: BaseRecord) {
  currentRow.value = row
  confirmIdempotencyKey.value = createIdempotencyKey()
  confirmForm.totalPaidAmount = undefined
  confirmForm.remark = ''
  confirmVisible.value = true
}

async function submitConfirm() {
  if (!currentRow.value?.id) {
    return
  }

  await settlementApi.confirm(currentRow.value.id, confirmForm, confirmIdempotencyKey.value ||= createIdempotencyKey())
  confirmIdempotencyKey.value = undefined
  ElMessage.success('对账已确认')
  confirmVisible.value = false
  loadData()
}

function openPayment(row: BaseRecord) {
  currentRow.value = row
  paymentIdempotencyKey.value = createIdempotencyKey()
  paymentForm.paymentAmount = undefined
  paymentForm.paymentMethod = 'BANK_TRANSFER'
  paymentForm.remark = ''
  paymentVisible.value = true
}

async function submitPayment() {
  if (!currentRow.value?.id) {
    return
  }

  await settlementApi.recordPayment(currentRow.value.id, paymentForm, paymentIdempotencyKey.value ||= createIdempotencyKey())
  paymentIdempotencyKey.value = undefined
  ElMessage.success('付款已记录')
  paymentVisible.value = false
  loadData()
}

async function searchSuppliers(keyword: string) {
  optionLoading.value = true

  try {
    const data = await supplierApi.page({ keyword, page: 1, pageSize: 20 })
    suppliers.value = data.records || []
  } finally {
    optionLoading.value = false
  }
}

async function searchWarehouses(keyword: string) {
  optionLoading.value = true

  try {
    const data = await warehouseApi.page({ keyword, page: 1, pageSize: 20 })
    warehouses.value = data.records || []
  } finally {
    optionLoading.value = false
  }
}

async function searchSkus(keyword: string) {
  optionLoading.value = true

  try {
    const data = await skuApi.page({ keyword, page: 1, pageSize: 20 })
    skus.value = data.records || []
  } finally {
    optionLoading.value = false
  }
}

async function searchPendingOrders(keyword: string) {
  optionLoading.value = true

  try {
    const data = await purchaseOrderApi.pendingReceipt({ keyword, page: 1, pageSize: 20 })
    pendingOrders.value = data.records || []
  } finally {
    optionLoading.value = false
  }
}

async function searchPurchaseOrders(keyword: string) {
  optionLoading.value = true

  try {
    const data = await purchaseOrderApi.page({ keyword, page: 1, pageSize: 20 })
    purchaseOrders.value = data.records || []
  } finally {
    optionLoading.value = false
  }
}

async function applyReceiptCandidate(orderId: string | number) {
  const candidate = await purchaseOrderApi.receiptCandidates(orderId)
  receiptForm.purchaseOrderId = orderId
  receiptForm.supplierId = candidate.supplierId as string | number
  receiptForm.items = Array.isArray(candidate.items)
    ? (candidate.items as BaseRecord[]).map((item) => ({
        skuId: item.skuId as string | number,
        quantity: Number(item.remainingQuantity || item.pendingQuantity || 0),
        unitPrice: Number(item.unitPrice || 0),
        productionDate: '',
        expiryDate: '',
        remark: ''
      }))
    : []
}

async function selectSkuForOrder(index: number, skuId: string | number) {
  const sku = skus.value.find((item) => item.id === skuId)

  if (sku?.purchasePrice && !orderForm.items[index].unitPrice) {
    orderForm.items[index].unitPrice = Number(sku.purchasePrice)
  }
}

async function selectSkuForReceipt(index: number, skuId: string | number) {
  const sku = skus.value.find((item) => item.id === skuId)

  if (sku?.purchasePrice && !receiptForm.items[index].unitPrice) {
    receiptForm.items[index].unitPrice = Number(sku.purchasePrice)
  }
}

function resetModule() {
  resetQueryFields()
  records.value = []
  hasMore.value = false
  detailRecord.value = null
  loadData()
}

watch(() => route.meta.purchaseModule, resetModule)
onMounted(loadData)
</script>

<template>
  <div class="page">
    <div class="page-header">
      <div>
        <h1>{{ config.title }}</h1>
        <p>{{ config.description }}</p>
      </div>
      <el-button type="primary" :icon="Plus" @click="openCreate">{{ config.addTitle }}</el-button>
    </div>

    <el-card shadow="never" class="section-card">
      <el-form class="filter-form" :model="query" label-width="86px">
        <el-form-item v-if="config.searchFields.includes('keyword')" label="关键词">
          <el-input v-model="query.keyword" clearable placeholder="输入关键词搜索" @keyup.enter="search" />
        </el-form-item>
        <el-form-item v-if="config.searchFields.includes('supplierId')" label="供应商">
          <el-select
            v-model="query.supplierId"
            filterable
            remote
            clearable
            placeholder="搜索供应商"
            :remote-method="searchSuppliers"
            :loading="optionLoading"
          >
            <el-option v-for="supplier in suppliers" :key="supplier.id" :label="supplier.supplierName as string" :value="supplier.id" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="config.searchFields.includes('warehouseId')" label="仓库">
          <el-select
            v-model="query.warehouseId"
            filterable
            remote
            clearable
            placeholder="搜索仓库"
            :remote-method="searchWarehouses"
            :loading="optionLoading"
          >
            <el-option v-for="warehouse in warehouses" :key="warehouse.id" :label="warehouse.warehouseName as string" :value="warehouse.id" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="config.searchFields.includes('orderStatus')" label="订单状态">
          <el-select v-model="query.orderStatus" clearable placeholder="请选择订单状态">
            <el-option label="等待入库" value="WAITING" />
            <el-option label="部分入库" value="PARTIAL" />
            <el-option label="已完成" value="COMPLETED" />
            <el-option label="已取消" value="CANCELLED" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="config.searchFields.includes('inspectionStatus')" label="验收状态">
          <el-select v-model="query.inspectionStatus" clearable placeholder="请选择验收状态">
            <el-option label="待验收" value="PENDING" />
            <el-option label="合格" value="PASSED" />
            <el-option label="部分合格" value="PARTIAL_PASSED" />
            <el-option label="不合格" value="FAILED" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="config.searchFields.includes('settlementStatus')" label="结算状态">
          <el-select v-model="query.settlementStatus" clearable placeholder="请选择结算状态">
            <el-option label="进行中" value="ONGOING" />
            <el-option label="已完成" value="COMPLETED" />
            <el-option label="已取消" value="CANCELLED" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="config.searchFields.includes('startDate')" label="开始日期">
          <el-date-picker v-model="query.startDate" value-format="YYYY-MM-DD" type="date" placeholder="开始日期" />
        </el-form-item>
        <el-form-item v-if="config.searchFields.includes('endDate')" label="结束日期">
          <el-date-picker v-model="query.endDate" value-format="YYYY-MM-DD" type="date" placeholder="结束日期" />
        </el-form-item>
        <el-form-item class="filter-actions">
          <el-button type="primary" :icon="Search" @click="search">查询</el-button>
          <el-button :icon="Refresh" @click="resetSearch">重置</el-button>
        </el-form-item>
      </el-form>

      <el-table v-loading="loading" :data="records" border class="data-table">
        <el-table-column v-for="column in config.tableColumns" :key="column" :prop="column" :label="getFieldLabel(column)" min-width="140">
          <template #default="{ row }">{{ formatFieldValue(row[column], column) }}</template>
        </el-table-column>
        <el-table-column label="操作" fixed="right" width="320">
          <template #default="{ row }">
            <el-button link type="primary" @click="showDetail(row)">查看详情</el-button>
            <el-button v-if="moduleKey === 'orders' && !['COMPLETED', 'CANCELLED'].includes(String(row.orderStatus))" link type="primary" :icon="Edit" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="moduleKey === 'orders' && !['COMPLETED', 'CANCELLED'].includes(String(row.orderStatus))" link type="warning" @click="openCancel(row)">取消</el-button>
            <el-button v-if="moduleKey === 'receipts' && row.inspectionStatus === 'PENDING'" link type="primary" @click="openInspect(row)">验收</el-button>
            <el-button v-if="moduleKey === 'settlements'" link type="primary" @click="openConfirm(row)">确认对账</el-button>
            <el-button v-if="moduleKey === 'settlements'" link type="primary" @click="openPayment(row)">记录付款</el-button>
            <el-button v-if="isAdmin && config.api.remove" link type="danger" :icon="Delete" @click="deleteRow(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-empty v-if="!loading && records.length === 0" description="暂无数据" />
      <div class="pagination-row">
        <NoCountPagination :current="Number(query.page)" :size="Number(query.pageSize)" :has-more="hasMore" :loading="loading" @page-change="changePage" @size-change="changePageSize" />
      </div>
    </el-card>

    <el-drawer v-model="detailVisible" title="详情" size="760px">
      <div v-loading="detailLoading">
        <el-descriptions v-if="detailFields.length" :column="1" border>
          <el-descriptions-item v-for="[key, value] in detailFields" :key="key" :label="getFieldLabel(key)">
            {{ formatFieldValue(value, key) }}
          </el-descriptions-item>
        </el-descriptions>
        <el-table v-if="detailItems.length" :data="detailItems" border class="nested-table detail-section">
          <el-table-column v-for="column in config.itemColumns" :key="column" :prop="column" :label="getFieldLabel(column)" min-width="130">
            <template #default="{ row }">{{ formatFieldValue(row[column], column) }}</template>
          </el-table-column>
        </el-table>
        <el-empty v-if="!detailFields.length && !detailItems.length" description="暂无详情数据" />
      </div>
    </el-drawer>

    <el-drawer v-model="formVisible" :title="isEdit ? `编辑${config.title}` : config.addTitle" size="860px">
      <el-form ref="formRef" :model="moduleKey === 'orders' ? orderForm : moduleKey === 'receipts' ? receiptForm : settlementForm" :rules="formRules" label-width="96px">
        <template v-if="moduleKey === 'orders'">
          <el-form-item label="供应商" prop="supplierId">
            <el-select v-model="orderForm.supplierId" filterable remote placeholder="搜索供应商" :remote-method="searchSuppliers" :loading="optionLoading" class="full-select">
              <el-option v-for="supplier in suppliers" :key="supplier.id" :label="supplier.supplierName as string" :value="supplier.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="交付日期">
            <el-date-picker v-model="orderForm.deliveryDate" value-format="YYYY-MM-DD" type="date" placeholder="选择交付日期" class="full-select" />
          </el-form-item>
          <el-form-item label="备注">
            <el-input v-model="orderForm.remark" type="textarea" :rows="3" />
          </el-form-item>
          <div class="form-section-title">采购明细</div>
          <el-table :data="orderForm.items" border class="nested-table">
            <el-table-column label="SKU" min-width="220">
              <template #default="{ row, $index }">
                <el-select v-model="row.skuId" filterable remote placeholder="搜索 SKU" :remote-method="searchSkus" :loading="optionLoading" @change="selectSkuForOrder($index, row.skuId)">
                  <el-option v-for="sku in skus" :key="sku.id" :label="`${sku.skuName || ''} ${sku.spec || ''}`" :value="sku.id" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column label="数量" width="150"><template #default="{ row }"><el-input-number v-model="row.quantity" :min="0" /></template></el-table-column>
            <el-table-column label="单价" width="150"><template #default="{ row }"><el-input-number v-model="row.unitPrice" :min="0" /></template></el-table-column>
            <el-table-column label="备注" min-width="180"><template #default="{ row }"><el-input v-model="row.remark" /></template></el-table-column>
            <el-table-column label="操作" width="90"><template #default="{ $index }"><el-button link type="danger" @click="removeOrderItem($index)">删除</el-button></template></el-table-column>
          </el-table>
          <el-button class="table-add-button" @click="addOrderItem">添加明细</el-button>
        </template>

        <template v-else-if="moduleKey === 'receipts'">
          <el-form-item label="采购订单">
            <el-select v-model="receiptForm.purchaseOrderId" filterable remote clearable placeholder="搜索待入库采购订单" :remote-method="searchPendingOrders" :loading="optionLoading" class="full-select" @change="applyReceiptCandidate">
              <el-option v-for="order in pendingOrders" :key="order.id" :label="`${order.orderNo || ''} ${order.supplierName || ''}`" :value="order.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="入库仓库" prop="warehouseId">
            <el-select v-model="receiptForm.warehouseId" filterable remote placeholder="搜索仓库" :remote-method="searchWarehouses" :loading="optionLoading" class="full-select">
              <el-option v-for="warehouse in warehouses" :key="warehouse.id" :label="warehouse.warehouseName as string" :value="warehouse.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="供应商" prop="supplierId">
            <el-select v-model="receiptForm.supplierId" filterable remote placeholder="搜索供应商" :remote-method="searchSuppliers" :loading="optionLoading" class="full-select">
              <el-option v-for="supplier in suppliers" :key="supplier.id" :label="supplier.supplierName as string" :value="supplier.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="备注"><el-input v-model="receiptForm.remark" type="textarea" :rows="3" /></el-form-item>
          <div class="form-section-title">入库明细</div>
          <el-table :data="receiptForm.items" border class="nested-table">
            <el-table-column label="SKU" min-width="220">
              <template #default="{ row, $index }">
                <el-select v-model="row.skuId" filterable remote placeholder="搜索 SKU" :remote-method="searchSkus" :loading="optionLoading" @change="selectSkuForReceipt($index, row.skuId)">
                  <el-option v-for="sku in skus" :key="sku.id" :label="`${sku.skuName || ''} ${sku.spec || ''}`" :value="sku.id" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column label="数量" width="140"><template #default="{ row }"><el-input-number v-model="row.quantity" :min="0" /></template></el-table-column>
            <el-table-column label="单价" width="110"><template #default="{ row }">{{ row.unitPrice != null ? '¥' + Number(row.unitPrice).toFixed(2) : '-' }}</template></el-table-column>
            <el-table-column label="生产日期" width="170"><template #default="{ row }"><el-date-picker v-model="row.productionDate" value-format="YYYY-MM-DD" type="date" /></template></el-table-column>
            <el-table-column label="有效日期" width="170"><template #default="{ row }"><el-date-picker v-model="row.expiryDate" value-format="YYYY-MM-DD" type="date" /></template></el-table-column>
            <el-table-column label="操作" width="90"><template #default="{ $index }"><el-button link type="danger" @click="removeReceiptItem($index)">删除</el-button></template></el-table-column>
          </el-table>
          <el-button class="table-add-button" @click="addReceiptItem">添加明细</el-button>
        </template>

        <template v-else>
          <el-form-item label="采购订单" prop="purchaseOrderId">
            <el-select v-model="settlementForm.purchaseOrderId" filterable remote clearable placeholder="搜索采购订单" :remote-method="searchPurchaseOrders" :loading="optionLoading" class="full-select">
              <el-option v-for="order in purchaseOrders" :key="order.id" :label="`${order.orderNo || ''} ${order.supplierName || ''}`" :value="order.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="备注"><el-input v-model="settlementForm.remark" type="textarea" :rows="3" /></el-form-item>
        </template>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitMainForm">保存</el-button>
      </template>
    </el-drawer>

    <el-dialog v-model="cancelVisible" title="取消采购订单" width="420px">
      <el-input v-model="cancelForm.remark" type="textarea" :rows="4" placeholder="请输入取消原因" />
      <template #footer><el-button @click="cancelVisible = false">取消</el-button><el-button type="primary" @click="submitCancel">确认取消</el-button></template>
    </el-dialog>

    <el-dialog v-model="inspectVisible" title="货品验收" width="760px">
      <el-table :data="inspectionItems" border>
        <el-table-column label="合格数量" width="180"><template #default="{ row }"><el-input-number v-model="row.passedQuantity" :min="0" /></template></el-table-column>
        <el-table-column label="不合格数量" width="180"><template #default="{ row }"><el-input-number v-model="row.failedQuantity" :min="0" /></template></el-table-column>
        <el-table-column label="验收备注"><template #default="{ row }"><el-input v-model="row.inspectionRemark" /></template></el-table-column>
      </el-table>
      <template #footer><el-button @click="inspectVisible = false">取消</el-button><el-button type="primary" @click="submitInspection">提交验收</el-button></template>
    </el-dialog>

    <el-dialog v-model="confirmVisible" title="确认对账" width="420px">
      <el-form :model="confirmForm" label-width="96px">
        <el-form-item label="已付金额"><el-input-number v-model="confirmForm.totalPaidAmount" :min="0" class="full-select" /></el-form-item>
        <el-form-item label="备注"><el-input v-model="confirmForm.remark" type="textarea" :rows="3" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="confirmVisible = false">取消</el-button><el-button type="primary" @click="submitConfirm">确认</el-button></template>
    </el-dialog>

    <el-dialog v-model="paymentVisible" title="记录付款" width="420px">
      <el-form :model="paymentForm" label-width="96px">
        <el-form-item label="付款金额"><el-input-number v-model="paymentForm.paymentAmount" :min="0" class="full-select" /></el-form-item>
        <el-form-item label="付款方式">
          <el-select v-model="paymentForm.paymentMethod" class="full-select">
            <el-option label="银行转账" value="BANK_TRANSFER" />
            <el-option label="现金" value="CASH" />
            <el-option label="微信" value="WECHAT" />
            <el-option label="支付宝" value="ALIPAY" />
            <el-option label="其他" value="OTHER" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="paymentForm.remark" type="textarea" :rows="3" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="paymentVisible = false">取消</el-button><el-button type="primary" @click="submitPayment">保存</el-button></template>
    </el-dialog>
  </div>
</template>
