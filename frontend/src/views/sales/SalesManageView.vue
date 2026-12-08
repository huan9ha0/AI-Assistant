<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Delete, Edit, Plus, Refresh, Search } from '@element-plus/icons-vue'
import { authApi } from '@/api/auth'
import { skuApi, warehouseApi, type BaseRecord } from '@/api/baseData'
import {
  contractApi,
  outboundNoteApi,
  salesOrderApi,
  type ContractForm,
  type OutboundNoteItemForm,
  type SalesOrderItemForm,
  type SalesQuoteForm
} from '@/api/sales'
import { createIdempotencyKey } from '@/api/idempotency'
import NoCountPagination from '@/components/NoCountPagination.vue'
import { inventoryApi } from '@/api/inventory'
import { formatFieldValue, getFieldLabel, shouldDisplayField } from '@/utils/fieldDisplay'
import { salesConfigs, type SalesModuleConfig, type SalesModuleKey } from '@/views/sales/salesConfig'
import { useUserStore } from '@/stores/user'
import type { MerchantSearchItem, PageQuery } from '@/types/api'

const route = useRoute()
const userStore = useUserStore()
const loading = ref(false)
const saving = ref(false)
const detailLoading = ref(false)
const optionLoading = ref(false)
const detailVisible = ref(false)
const orderVisible = ref(false)
const quoteVisible = ref(false)
const remarkVisible = ref(false)
const contractVisible = ref(false)
const outboundVisible = ref(false)
const isEdit = ref(false)
const records = ref<BaseRecord[]>([])
const detailRecord = ref<BaseRecord | null>(null)
const currentRow = ref<BaseRecord | null>(null)
const pendingContractOrders = ref<BaseRecord[]>([])
const merchants = ref<MerchantSearchItem[]>([])
const skus = ref<BaseRecord[]>([])
const warehouses = ref<BaseRecord[]>([])
const batches = ref<BaseRecord[]>([])
const acceptedOrders = ref<BaseRecord[]>([])
const hasMore = ref(false)
let requestVersion = 0
const formRef = ref<FormInstance>()
const orderIdempotencyKey = ref<string>()
const contractIdempotencyKey = ref<string>()
const outboundIdempotencyKey = ref<string>()

const query = reactive<Record<string, unknown>>({
  keyword: '',
  page: 1,
  pageSize: 20
})

const orderForm = reactive({
  remark: '',
  items: [] as SalesOrderItemForm[]
})

const quoteForm = reactive<SalesQuoteForm>({
  action: 'ACCEPT',
  validUntil: '',
  paymentTerms: '',
  remark: '',
  items: []
})

const remarkForm = reactive({
  action: '' as 'ACCEPT_QUOTE' | 'REJECT_QUOTE' | 'SIGN_ORDER' | 'CANCEL_ORDER' | 'SEND_CONTRACT' | 'SIGN_CONTRACT' | 'REJECT_CONTRACT' | 'SUBMIT_OUTBOUND' | 'CANCEL_OUTBOUND' | 'SHIP_OUTBOUND' | '',
  remark: ''
})

const contractForm = reactive<ContractForm>({
  salesOrderId: undefined,
  contractName: '',
  expiryDate: '',
  remark: ''
})

const outboundForm = reactive({
  sourceType: 'MANUAL',
  sourceId: undefined as string | number | undefined,
  warehouseId: undefined as string | number | undefined,
  outboundType: 'SALES_OUT',
  remark: '',
  items: [] as OutboundNoteItemForm[]
})

const moduleKey = computed(() => route.meta.salesModule as SalesModuleKey)
const config = computed(() => salesConfigs[moduleKey.value] as SalesModuleConfig)
const isAdmin = computed(() => userStore.roleId === 1)
const canCreate = computed(() => Boolean(config.value.canCreate))
const detailFields = computed(() => {
  if (!detailRecord.value) {
    return []
  }

  return config.value.detailFields
    .filter((key) => shouldDisplayField(key) && Object.prototype.hasOwnProperty.call(detailRecord.value, key))
    .map((key) => [key, detailRecord.value?.[key]] as [string, unknown])
})
const detailItems = computed(() => {
  const itemField = config.value.itemField
  const value = itemField ? detailRecord.value?.[itemField] : undefined
  return Array.isArray(value) ? (value as BaseRecord[]) : []
})
const orderRules = computed<FormRules>(() => ({}))
const contractRules = computed<FormRules>(() => ({
  salesOrderId: [{ required: true, message: '请选择销售订单', trigger: 'change' }],
  contractName: [{ required: true, message: '请输入合同名称', trigger: 'blur' }],
  expiryDate: [{ required: true, message: '请选择截止日期', trigger: 'change' }]
}))
const outboundRules = computed<FormRules>(() => ({
  warehouseId: [{ required: true, message: '请选择出库仓库', trigger: 'change' }],
  outboundType: [{ required: true, message: '请选择出库类型', trigger: 'change' }]
}))

function resetQueryFields() {
  Object.keys(query).forEach((key) => delete query[key])
  query.keyword = ''
  query.page = 1
  query.pageSize = 20
}

function buildParams() {
  const params = Object.fromEntries(
    Object.entries(query).filter(([, value]) => value !== '' && value !== undefined && value !== null)
  ) as PageQuery

  if (moduleKey.value === 'customerOrders' && !params.orderStatus) {
    params.orderStatus = 'ORDER_STAGE'
  }

  if (moduleKey.value === 'customerContracts') {
    if (params.customerContractStatus === 'PENDING_PROCESS') {
      delete params.contractStatus
    } else if (params.customerContractStatus) {
      params.contractStatus = params.customerContractStatus
    }
    delete params.customerContractStatus
  }

  return params
}

async function loadData() {
  const version = ++requestVersion
  loading.value = true

  try {
    const data = await config.value.api.page(buildParams())
    if (version !== requestVersion) return true
    if (moduleKey.value === 'customerContracts') {
      const pendingOrders = await loadPendingContractOrders()
      if (version !== requestVersion) return true
      const contractRecords = data.records || []
      const mergedRecords = shouldShowPendingContractOrders() ? [...pendingOrders, ...contractRecords] : contractRecords
      pendingContractOrders.value = pendingOrders
      records.value = mergedRecords
    } else {
      records.value = decorateCustomerRows(data.records || [])
    }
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

function shouldShowPendingContractOrders() {
  return !query.customerContractStatus || query.customerContractStatus === 'PENDING_PROCESS'
}

async function loadPendingContractOrders() {
  const data = await salesOrderApi.page({
    keyword: query.keyword as string | undefined,
    orderStatus: 'ACCEPTED',
    page: 1,
    pageSize: 50
  })

  return (data.records || []).map((row) => ({
    ...row,
    id: `order-${row.id}`,
    orderId: row.id,
    contractStatus: 'PENDING_PROCESS',
    contractNo: '-',
    contractName: row.orderNo ? `报价 ${row.orderNo}` : '待生成合同',
    salesOrderNo: row.orderNo,
    __recordType: 'pendingContractOrder'
  }))
}

function decorateCustomerRows(rows: BaseRecord[]) {
  if (moduleKey.value === 'customerQuotations') {
    return rows.map((row) => ({
      ...row,
      quoteDisplayStatus: getCustomerQuoteStatus(row.orderStatus)
    }))
  }

  return rows
}

function getCustomerQuoteStatus(status: unknown) {
  if (status === 'QUOTATION_REQUEST') {
    return 'PENDING_PROCESS'
  }
  if (status === 'PENDING_ACCEPT') {
    return 'PENDING_CONFIRM'
  }
  if (status === 'INVENTORY_PENDING') {
    return 'PROCESSING'
  }
  if (status === 'INVENTORY_FAILED') {
    return 'FAILED'
  }
  if (['ACCEPTED', 'PENDING_SIGN', 'PREPARING', 'SHIPPED', 'COMPLETED'].includes(String(status))) {
    return 'COMPLETED'
  }
  return status
}

function getDisplayValue(row: BaseRecord, column: string) {
  if (moduleKey.value === 'customerQuotations' && column === 'quoteDisplayStatus') {
    return formatFieldValue(row.quoteDisplayStatus, 'quoteDisplayStatus')
  }

  if (moduleKey.value === 'customerContracts' && column === 'contractStatus') {
    return formatFieldValue(row.contractStatus, 'customerContractStatus')
  }

  return formatFieldValue(row[column], column)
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
  if (row.__recordType === 'pendingContractOrder') {
    if (!row.orderId) {
      return
    }
    detailVisible.value = true
    detailRecord.value = row
    detailLoading.value = true
    try {
      detailRecord.value = await salesOrderApi.detail(row.orderId as string | number)
    } finally {
      detailLoading.value = false
    }
    return
  }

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
  orderForm.remark = ''
  orderForm.items = [{ skuId: undefined, quantity: undefined, unitPrice: undefined, remark: '' }]
}

function openOrderCreate() {
  resetOrderForm()
  orderVisible.value = true
}

function addOrderItem() {
  orderForm.items.push({ skuId: undefined, quantity: undefined, unitPrice: undefined, remark: '' })
}

function removeOrderItem(index: number) {
  orderForm.items.splice(index, 1)
}

async function selectSkuForOrder(index: number, skuId: string | number) {
  const sku = skus.value.find((item) => item.id === skuId)

  if (sku?.salesPrice && !orderForm.items[index].unitPrice) {
    orderForm.items[index].unitPrice = Number(sku.salesPrice)
  }
}

async function submitOrder() {
  await formRef.value?.validate()

  if (!orderForm.items.length) {
    ElMessage.warning('请至少添加一条销售明细')
    return
  }

  saving.value = true

  try {
    await salesOrderApi.create(orderForm, orderIdempotencyKey.value ||= createIdempotencyKey())
    orderIdempotencyKey.value = undefined
    ElMessage.success('销售订单已创建')
    orderVisible.value = false
    loadData()
  } finally {
    saving.value = false
  }
}

async function openQuote(row: BaseRecord) {
  if (!row.id) {
    return
  }

  currentRow.value = row
  const detail = await salesOrderApi.detail(row.id)
  quoteForm.action = 'ACCEPT'
  quoteForm.validUntil = detail.validUntil ? String(detail.validUntil) : ''
  quoteForm.paymentTerms = detail.paymentTerms ? String(detail.paymentTerms) : ''
  quoteForm.remark = detail.remark ? String(detail.remark) : ''
  quoteForm.items = Array.isArray(detail.items)
    ? (detail.items as BaseRecord[]).map((item) => ({
        id: item.id as string | number,
        skuCode: item.skuCode ? String(item.skuCode) : '',
        skuName: item.skuName ? String(item.skuName) : '',
        spec: item.spec ? String(item.spec) : '',
        unit: item.unit ? String(item.unit) : '',
        quantity: Number(item.quantity || 0),
        unitPrice: Number(item.unitPrice || 0)
      }))
    : []
  detailRecord.value = detail
  quoteVisible.value = true
}

async function submitQuote() {
  if (!currentRow.value?.id) {
    return
  }

  await salesOrderApi.quote(currentRow.value.id, {
    ...quoteForm,
    items: quoteForm.items?.map((item) => ({ id: item.id, unitPrice: item.unitPrice }))
  })
  ElMessage.success(quoteForm.action === 'ACCEPT' ? '报价已提交给客户' : '报价已拒绝')
  quoteVisible.value = false
  loadData()
}

function openRemarkAction(row: BaseRecord, action: typeof remarkForm.action) {
  currentRow.value = row
  remarkForm.action = action
  remarkForm.remark = ''
  remarkVisible.value = true
}

async function submitRemarkAction() {
  if (!currentRow.value?.id || !remarkForm.action) {
    return
  }

  const id = currentRow.value.id

  if (remarkForm.action === 'ACCEPT_QUOTE') {
    await salesOrderApi.acceptQuote(id, 'ACCEPT')
  } else if (remarkForm.action === 'REJECT_QUOTE') {
    await salesOrderApi.acceptQuote(id, 'REJECT')
  } else if (remarkForm.action === 'SIGN_ORDER') {
    await salesOrderApi.sign(id, remarkForm.remark)
  } else if (remarkForm.action === 'CANCEL_ORDER') {
    await salesOrderApi.cancel(id, remarkForm.remark)
  } else if (remarkForm.action === 'SEND_CONTRACT') {
    await contractApi.send(id)
  } else if (remarkForm.action === 'SIGN_CONTRACT') {
    await contractApi.sign(id)
  } else if (remarkForm.action === 'REJECT_CONTRACT') {
    await contractApi.reject(id, remarkForm.remark)
  } else if (remarkForm.action === 'SUBMIT_OUTBOUND') {
    await outboundNoteApi.submit(id)
  } else if (remarkForm.action === 'CANCEL_OUTBOUND') {
    await outboundNoteApi.cancel(id)
  } else if (remarkForm.action === 'SHIP_OUTBOUND') {
    await outboundNoteApi.ship(id)
  }

  ElMessage.success('操作成功')
  remarkVisible.value = false
  loadData()
}

function resetContractForm() {
  contractIdempotencyKey.value = createIdempotencyKey()
  contractForm.salesOrderId = undefined
  contractForm.contractName = ''
  contractForm.expiryDate = ''
  contractForm.remark = ''
}

function openContractCreate() {
  resetContractForm()
  contractVisible.value = true
}

async function submitContract() {
  await formRef.value?.validate()
  saving.value = true

  try {
    await contractApi.create(contractForm, contractIdempotencyKey.value ||= createIdempotencyKey())
    contractIdempotencyKey.value = undefined
    ElMessage.success('合同已创建')
    contractVisible.value = false
    loadData()
  } finally {
    saving.value = false
  }
}

function resetOutboundForm() {
  outboundIdempotencyKey.value = createIdempotencyKey()
  isEdit.value = false
  currentRow.value = null
  outboundForm.sourceType = 'MANUAL'
  outboundForm.sourceId = undefined
  outboundForm.warehouseId = undefined
  outboundForm.outboundType = 'SALES_OUT'
  outboundForm.remark = ''
  outboundForm.items = [{ skuId: undefined, batchId: undefined, plannedQuantity: undefined, remark: '' }]
}

function openOutboundCreate() {
  resetOutboundForm()
  outboundVisible.value = true
}

async function openOutboundEdit(row: BaseRecord) {
  if (!row.id) {
    return
  }

  isEdit.value = true
  currentRow.value = row
  const detail = await outboundNoteApi.detail(row.id)
  outboundForm.sourceType = detail.sourceType ? String(detail.sourceType) : 'MANUAL'
  outboundForm.sourceId = detail.sourceId as string | number | undefined
  outboundForm.warehouseId = detail.warehouseId as string | number | undefined
  outboundForm.outboundType = detail.outboundType ? String(detail.outboundType) : 'SALES_OUT'
  outboundForm.remark = detail.remark ? String(detail.remark) : ''
  outboundForm.items = Array.isArray(detail.items)
    ? (detail.items as BaseRecord[]).map((item) => ({
        id: item.id as string | number,
        sourceItemId: item.sourceItemId as string | number | undefined,
        skuId: item.skuId as string | number | undefined,
        batchId: item.batchId as string | number | undefined,
        plannedQuantity: Number(item.plannedQuantity || 0),
        remark: item.remark ? String(item.remark) : ''
      }))
    : []
  outboundVisible.value = true
}

function addOutboundItem() {
  outboundForm.items.push({ skuId: undefined, batchId: undefined, plannedQuantity: undefined, remark: '' })
}

function removeOutboundItem(index: number) {
  outboundForm.items.splice(index, 1)
}

async function submitOutbound() {
  await formRef.value?.validate()

  if (!outboundForm.items.length) {
    ElMessage.warning('请至少添加一条出库明细')
    return
  }

  saving.value = true

  try {
    if (isEdit.value && currentRow.value?.id) {
      await outboundNoteApi.update(currentRow.value.id, outboundForm)
      ElMessage.success('出库单已保存')
    } else {
      await outboundNoteApi.create(outboundForm, outboundIdempotencyKey.value ||= createIdempotencyKey())
      outboundIdempotencyKey.value = undefined
      ElMessage.success('出库单已创建')
    }

    outboundVisible.value = false
    loadData()
  } finally {
    saving.value = false
  }
}

async function deleteOutbound(row: BaseRecord) {
  if (!row.id) {
    return
  }

  await ElMessageBox.confirm('确认删除这张出库单吗？删除后不可恢复。', '删除确认', {
    confirmButtonText: '删除',
    cancelButtonText: '取消',
    type: 'warning'
  })
  await outboundNoteApi.remove(row.id)
  ElMessage.success('删除成功')
  loadData()
}

async function searchMerchants(keyword: string) {
  optionLoading.value = true

  try {
    merchants.value = await authApi.searchMerchants(keyword)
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

async function searchWarehouses(keyword: string) {
  optionLoading.value = true

  try {
    const data = await warehouseApi.page({ keyword, page: 1, pageSize: 20 })
    warehouses.value = data.records || []
  } finally {
    optionLoading.value = false
  }
}

async function searchBatches(keyword: string) {
  optionLoading.value = true

  try {
    const data = await inventoryApi.batches({ keyword, page: 1, pageSize: 20 })
    batches.value = data.records || []
  } finally {
    optionLoading.value = false
  }
}

async function searchAcceptedOrders(keyword: string) {
  optionLoading.value = true

  try {
    const data = await salesOrderApi.page({ keyword, orderStatus: 'ACCEPTED', page: 1, pageSize: 20 })
    acceptedOrders.value = data.records || []
  } finally {
    optionLoading.value = false
  }
}

function createByModule() {
  if (['orders', 'customerOrders', 'customerQuotations'].includes(moduleKey.value)) {
    openOrderCreate()
  } else if (moduleKey.value === 'contracts') {
    openContractCreate()
  } else if (moduleKey.value === 'outboundNotes') {
    openOutboundCreate()
  }
}

function remarkTitle() {
  const titles: Record<string, string> = {
    ACCEPT_QUOTE: '接受报价',
    REJECT_QUOTE: '拒绝报价',
    SIGN_ORDER: '签收订单',
    CANCEL_ORDER: '取消订单',
    SEND_CONTRACT: '发送合同',
    SIGN_CONTRACT: '签署合同',
    REJECT_CONTRACT: '拒绝合同',
    SUBMIT_OUTBOUND: '提交出库单',
    CANCEL_OUTBOUND: '取消出库单',
    SHIP_OUTBOUND: '确认出库'
  }
  return titles[remarkForm.action] || '确认操作'
}

function resetModule() {
  resetQueryFields()
  records.value = []
  detailRecord.value = null
  hasMore.value = false
  loadData()
}

watch(() => route.meta.salesModule, resetModule)
onMounted(loadData)
</script>

<template>
  <div class="page">
    <div class="page-header">
      <div>
        <h1>{{ config.title }}</h1>
        <p>{{ config.description }}</p>
      </div>
      <el-button v-if="canCreate" type="primary" :icon="Plus" @click="createByModule">{{ config.key === 'contracts' ? '新增合同' : config.key === 'outboundNotes' ? '新增出库单' : '新增销售订单' }}</el-button>
    </div>

    <el-card shadow="never" class="section-card">
      <el-form class="filter-form" :model="query" label-width="90px">
        <el-form-item v-if="config.searchFields.includes('keyword')" label="关键词">
          <el-input v-model="query.keyword" clearable placeholder="输入关键词搜索" @keyup.enter="search" />
        </el-form-item>
        <el-form-item v-if="config.searchFields.includes('merchantId')" label="商户">
          <el-select v-model="query.merchantId" filterable remote clearable placeholder="搜索商户" :remote-method="searchMerchants" :loading="optionLoading">
            <el-option v-for="merchant in merchants" :key="merchant.id" :label="merchant.merchantName" :value="merchant.id" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="config.searchFields.includes('warehouseId')" label="仓库">
          <el-select v-model="query.warehouseId" filterable remote clearable placeholder="搜索仓库" :remote-method="searchWarehouses" :loading="optionLoading">
            <el-option v-for="warehouse in warehouses" :key="warehouse.id" :label="warehouse.warehouseName as string" :value="warehouse.id" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="config.searchFields.includes('orderStatus')" label="订单状态">
          <el-select v-model="query.orderStatus" clearable placeholder="请选择订单状态">
            <template v-if="moduleKey === 'customerOrders'">
              <el-option label="待签署合同" value="PENDING_SIGN" />
              <el-option label="备货中" value="PREPARING" />
              <el-option label="已发货" value="SHIPPED" />
              <el-option label="已完成" value="COMPLETED" />
            </template>
            <template v-else>
            <el-option label="报价请求" value="QUOTATION_REQUEST" />
            <el-option label="待接受" value="PENDING_ACCEPT" />
            <el-option label="已接受" value="ACCEPTED" />
            <el-option label="待签字" value="PENDING_SIGN" />
            <el-option label="备货中" value="PREPARING" />
            <el-option label="已发货" value="SHIPPED" />
            <el-option label="已签收" value="SIGNED" />
            <el-option label="已完成" value="COMPLETED" />
            <el-option label="已取消" value="CANCELLED" />
            </template>
          </el-select>
        </el-form-item>
        <el-form-item v-if="config.searchFields.includes('quoteStatus')" label="报价状态">
          <el-select v-model="query.quoteStatus" clearable placeholder="请选择报价状态">
            <el-option label="待系统处理" value="PENDING_PROCESS" />
            <el-option label="待用户确认" value="PENDING_CONFIRM" />
            <el-option label="库存处理中" value="PROCESSING" />
            <el-option label="库存处理失败" value="FAILED" />
            <el-option label="已完成" value="COMPLETED" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="config.searchFields.includes('customerContractStatus')" label="合同状态">
          <el-select v-model="query.customerContractStatus" clearable placeholder="请选择合同状态">
            <el-option label="待系统处理" value="PENDING_PROCESS" />
            <el-option label="待用户签署" value="PENDING_CONFIRMATION" />
            <el-option label="已完成" value="EFFECTIVE" />
            <el-option label="已拒绝" value="REJECTED" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="config.searchFields.includes('contractStatus')" label="合同状态">
          <el-select v-model="query.contractStatus" clearable placeholder="请选择合同状态">
            <el-option label="草稿" value="DRAFT" />
            <el-option label="待签字" value="PENDING_CONFIRMATION" />
            <el-option label="生效中" value="EFFECTIVE" />
            <el-option label="已拒绝" value="REJECTED" />
            <el-option label="已过期" value="EXPIRED" />
            <el-option label="已终止" value="TERMINATED" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="config.searchFields.includes('outboundType')" label="出库类型">
          <el-select v-model="query.outboundType" clearable placeholder="请选择出库类型">
            <el-option label="销售出库" value="SALES_OUT" />
            <el-option label="调拨出库" value="TRANSFER_OUT" />
            <el-option label="退货出库" value="RETURN_OUT" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="config.searchFields.includes('outboundStatus')" label="出库状态">
          <el-select v-model="query.outboundStatus" clearable placeholder="请选择出库状态">
            <el-option label="草稿" value="DRAFT" />
            <el-option label="待出库" value="PENDING" />
            <el-option label="已发货" value="SHIPPED" />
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
          <template #default="{ row }">{{ getDisplayValue(row, column) }}</template>
        </el-table-column>
        <el-table-column label="操作" fixed="right" width="360">
          <template #default="{ row }">
            <el-button link type="primary" @click="showDetail(row)">查看详情</el-button>
            <template v-if="['orders', 'customerOrders', 'customerQuotations'].includes(moduleKey)">
              <el-button v-if="moduleKey === 'orders' && row.orderStatus === 'QUOTATION_REQUEST'" link type="primary" @click="openQuote(row)">处理报价</el-button>
              <el-button v-if="moduleKey === 'customerQuotations' && row.orderStatus === 'PENDING_ACCEPT'" link type="primary" @click="openRemarkAction(row, 'ACCEPT_QUOTE')">接受报价</el-button>
              <el-button v-if="moduleKey === 'customerQuotations' && ['QUOTATION_REQUEST', 'PENDING_ACCEPT'].includes(String(row.orderStatus))" link type="warning" @click="openRemarkAction(row, 'CANCEL_ORDER')">取消</el-button>
              <el-button v-if="moduleKey === 'customerOrders' && row.orderStatus === 'SHIPPED'" link type="primary" @click="openRemarkAction(row, 'SIGN_ORDER')">签收</el-button>
              <el-button v-if="moduleKey === 'orders' && !['COMPLETED', 'SHIPPED', 'CANCELLED'].includes(String(row.orderStatus))" link type="warning" @click="openRemarkAction(row, 'CANCEL_ORDER')">取消</el-button>
            </template>
            <template v-else-if="['contracts', 'customerContracts'].includes(moduleKey)">
              <el-button v-if="moduleKey === 'contracts' && row.contractStatus === 'DRAFT'" link type="primary" @click="openRemarkAction(row, 'SEND_CONTRACT')">发送</el-button>
              <el-button v-if="moduleKey === 'customerContracts' && row.__recordType !== 'pendingContractOrder' && row.contractStatus === 'PENDING_CONFIRMATION'" link type="primary" @click="openRemarkAction(row, 'SIGN_CONTRACT')">签署</el-button>
              <el-button v-if="moduleKey === 'customerContracts' && row.__recordType !== 'pendingContractOrder' && row.contractStatus === 'PENDING_CONFIRMATION'" link type="warning" @click="openRemarkAction(row, 'REJECT_CONTRACT')">拒绝</el-button>
            </template>
            <template v-else-if="moduleKey === 'outboundNotes'">
              <el-button v-if="row.outboundStatus !== 'SHIPPED' && row.outboundStatus !== 'CANCELLED'" link type="primary" :icon="Edit" @click="openOutboundEdit(row)">编辑</el-button>
              <el-button v-if="row.outboundStatus === 'DRAFT'" link type="primary" @click="openRemarkAction(row, 'SUBMIT_OUTBOUND')">提交</el-button>
              <el-button v-if="row.outboundStatus === 'PENDING'" link type="primary" @click="openRemarkAction(row, 'SHIP_OUTBOUND')">出库</el-button>
              <el-button v-if="['DRAFT', 'PENDING'].includes(String(row.outboundStatus))" link type="warning" @click="openRemarkAction(row, 'CANCEL_OUTBOUND')">取消</el-button>
              <el-button v-if="isAdmin && row.outboundStatus === 'DRAFT'" link type="danger" :icon="Delete" @click="deleteOutbound(row)">删除</el-button>
            </template>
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

    <el-drawer v-model="orderVisible" title="新增销售订单" size="860px">
      <el-form ref="formRef" :model="orderForm" :rules="orderRules" label-width="96px">
        <el-form-item label="备注"><el-input v-model="orderForm.remark" type="textarea" :rows="3" /></el-form-item>
        <div class="form-section-title">销售明细</div>
        <el-table :data="orderForm.items" border class="nested-table">
          <el-table-column label="SKU" min-width="220">
            <template #default="{ row, $index }">
              <el-select v-model="row.skuId" filterable remote placeholder="搜索 SKU" :remote-method="searchSkus" :loading="optionLoading" @change="selectSkuForOrder($index, row.skuId)">
                <el-option v-for="sku in skus" :key="sku.id" :label="`${sku.skuName || ''} ${sku.spec || ''}`" :value="sku.id" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="数量" width="150"><template #default="{ row }"><el-input-number v-model="row.quantity" :min="0" /></template></el-table-column>
          <el-table-column label="期望单价" width="150"><template #default="{ row }"><el-input-number v-model="row.unitPrice" :min="0" /></template></el-table-column>
          <el-table-column label="备注" min-width="180"><template #default="{ row }"><el-input v-model="row.remark" /></template></el-table-column>
          <el-table-column label="操作" width="90"><template #default="{ $index }"><el-button link type="danger" @click="removeOrderItem($index)">删除</el-button></template></el-table-column>
        </el-table>
        <el-button class="table-add-button" @click="addOrderItem">添加明细</el-button>
      </el-form>
      <template #footer><el-button @click="orderVisible = false">取消</el-button><el-button type="primary" :loading="saving" @click="submitOrder">保存</el-button></template>
    </el-drawer>

    <el-drawer v-model="quoteVisible" title="处理报价" size="760px">
      <el-form :model="quoteForm" label-width="96px">
        <el-form-item label="处理动作">
          <el-radio-group v-model="quoteForm.action">
            <el-radio-button label="ACCEPT">接受</el-radio-button>
            <el-radio-button label="REJECT">拒绝</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="报价有效期"><el-date-picker v-model="quoteForm.validUntil" value-format="YYYY-MM-DD" type="date" class="full-select" /></el-form-item>
        <el-form-item label="付款条款"><el-input v-model="quoteForm.paymentTerms" /></el-form-item>
        <el-form-item label="备注"><el-input v-model="quoteForm.remark" type="textarea" :rows="3" /></el-form-item>
        <div class="form-section-title">报价明细</div>
        <el-table :data="quoteForm.items" border class="nested-table">
          <el-table-column label="SKU 编码" prop="skuCode" min-width="130" />
          <el-table-column label="SKU 名称" prop="skuName" min-width="150" />
          <el-table-column label="规格" prop="spec" min-width="130" />
          <el-table-column label="数量" prop="quantity" width="120" />
          <el-table-column label="报价单价" width="180"><template #default="{ row }"><el-input-number v-model="row.unitPrice" :min="0" /></template></el-table-column>
        </el-table>
      </el-form>
      <template #footer><el-button @click="quoteVisible = false">取消</el-button><el-button type="primary" @click="submitQuote">提交</el-button></template>
    </el-drawer>

    <el-drawer v-model="contractVisible" title="新增合同" size="640px">
      <el-form ref="formRef" :model="contractForm" :rules="contractRules" label-width="110px">
        <el-form-item label="销售订单" prop="salesOrderId">
          <el-select v-model="contractForm.salesOrderId" filterable remote placeholder="搜索已接受销售订单" :remote-method="searchAcceptedOrders" :loading="optionLoading" class="full-select">
            <el-option v-for="order in acceptedOrders" :key="order.id" :label="`${order.orderNo || ''} ${order.merchantName || ''}`" :value="order.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="合同名称" prop="contractName"><el-input v-model="contractForm.contractName" /></el-form-item>
        <el-form-item label="截止日期" prop="expiryDate"><el-date-picker v-model="contractForm.expiryDate" value-format="YYYY-MM-DD" type="date" class="full-select" /></el-form-item>
        <el-form-item label="备注"><el-input v-model="contractForm.remark" type="textarea" :rows="3" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="contractVisible = false">取消</el-button><el-button type="primary" :loading="saving" @click="submitContract">保存</el-button></template>
    </el-drawer>

    <el-drawer v-model="outboundVisible" :title="isEdit ? '编辑出库单' : '新增出库单'" size="900px">
      <el-form ref="formRef" :model="outboundForm" :rules="outboundRules" label-width="96px">
        <el-form-item label="来源类型">
          <el-select v-model="outboundForm.sourceType" class="full-select">
            <el-option label="手工创建" value="MANUAL" />
            <el-option label="销售订单" value="SALES_ORDER" />
          </el-select>
        </el-form-item>
        <el-form-item label="出库仓库" prop="warehouseId">
          <el-select v-model="outboundForm.warehouseId" filterable remote placeholder="搜索仓库" :remote-method="searchWarehouses" :loading="optionLoading" class="full-select">
            <el-option v-for="warehouse in warehouses" :key="warehouse.id" :label="warehouse.warehouseName as string" :value="warehouse.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="出库类型" prop="outboundType">
          <el-select v-model="outboundForm.outboundType" class="full-select">
            <el-option label="销售出库" value="SALES_OUT" />
            <el-option label="调拨出库" value="TRANSFER_OUT" />
            <el-option label="退货出库" value="RETURN_OUT" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="outboundForm.remark" type="textarea" :rows="3" /></el-form-item>
        <div class="form-section-title">出库明细</div>
        <el-table :data="outboundForm.items" border class="nested-table">
          <el-table-column label="SKU" min-width="220">
            <template #default="{ row }">
              <el-select v-model="row.skuId" filterable remote placeholder="搜索 SKU" :remote-method="searchSkus" :loading="optionLoading">
                <el-option v-for="sku in skus" :key="sku.id" :label="`${sku.skuName || ''} ${sku.spec || ''}`" :value="sku.id" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="批次" min-width="220">
            <template #default="{ row }">
              <el-select v-model="row.batchId" filterable remote clearable placeholder="搜索批次" :remote-method="searchBatches" :loading="optionLoading">
                <el-option v-for="batch in batches" :key="batch.id" :label="`${batch.batchNo || ''} ${batch.skuName || ''}`" :value="batch.id" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="计划出库数量" width="180"><template #default="{ row }"><el-input-number v-model="row.plannedQuantity" :min="0" /></template></el-table-column>
          <el-table-column label="备注" min-width="180"><template #default="{ row }"><el-input v-model="row.remark" /></template></el-table-column>
          <el-table-column label="操作" width="90"><template #default="{ $index }"><el-button link type="danger" @click="removeOutboundItem($index)">删除</el-button></template></el-table-column>
        </el-table>
        <el-button class="table-add-button" @click="addOutboundItem">添加明细</el-button>
      </el-form>
      <template #footer><el-button @click="outboundVisible = false">取消</el-button><el-button type="primary" :loading="saving" @click="submitOutbound">保存</el-button></template>
    </el-drawer>

    <el-dialog v-model="remarkVisible" :title="remarkTitle()" width="460px">
      <el-input v-model="remarkForm.remark" type="textarea" :rows="4" placeholder="填写备注或原因" />
      <template #footer><el-button @click="remarkVisible = false">取消</el-button><el-button type="primary" @click="submitRemarkAction">确认</el-button></template>
    </el-dialog>
  </div>
</template>
