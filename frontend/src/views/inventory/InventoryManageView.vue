<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import { skuApi, warehouseApi, type BaseRecord } from '@/api/baseData'
import {
  inventoryApi,
  transferApi,
  type StocktakeItemForm,
  type TransferOutboundItemForm
} from '@/api/inventory'
import { createIdempotencyKey } from '@/api/idempotency'
import { formatFieldValue, getFieldLabel, shouldDisplayField } from '@/utils/fieldDisplay'
import {
  inventoryConfigs,
  type InventoryModuleConfig,
  type InventoryModuleKey
} from '@/views/inventory/inventoryConfig'
import { useUserStore } from '@/stores/user'
import type { CursorPageQuery, PageQuery } from '@/types/api'
import NoCountPagination from '@/components/NoCountPagination.vue'

const route = useRoute()
const userStore = useUserStore()
const loading = ref(false)
const saving = ref(false)
const detailLoading = ref(false)
const optionLoading = ref(false)
const detailVisible = ref(false)
const thresholdVisible = ref(false)
const stocktakeVisible = ref(false)
const approveVisible = ref(false)
const transferVisible = ref(false)
const transferReceiptVisible = ref(false)
const records = ref<BaseRecord[]>([])
const detailRecord = ref<BaseRecord | null>(null)
const currentRow = ref<BaseRecord | null>(null)
const warehouses = ref<BaseRecord[]>([])
const skus = ref<BaseRecord[]>([])
const batches = ref<BaseRecord[]>([])
const candidates = ref<BaseRecord[]>([])
const pendingTransfers = ref<BaseRecord[]>([])
const hasMore = ref(false)
const mainFormRef = ref<FormInstance>()
const stocktakeIdempotencyKey = ref<string>()
const transferIdempotencyKey = ref<string>()

const query = reactive<Record<string, unknown>>({
  keyword: '',
  page: 1,
  pageSize: 20
})

const thresholdForm = reactive({
  warehouseInventoryId: undefined as string | number | undefined,
  minQuantity: undefined as number | undefined,
  maxQuantity: undefined as number | undefined
})

const stocktakeForm = reactive({
  warehouseId: undefined as string | number | undefined,
  countType: 'PARTIAL',
  remark: '',
  items: [] as StocktakeItemForm[]
})

const approveForm = reactive({ action: 'APPROVE' as 'APPROVE' | 'REJECT', remark: '' })

const transferForm = reactive({
  sourceWarehouseId: undefined as string | number | undefined,
  targetWarehouseId: undefined as string | number | undefined,
  remark: '',
  items: [] as TransferOutboundItemForm[]
})

const transferReceiptForm = reactive({
  transferOrderId: undefined as string | number | undefined,
  remark: ''
})

let cursorRequestVersion = 0
type CursorPageStart = Pick<CursorPageQuery, 'lastCreateTime' | 'lastId'> & { filterSignature: string }
const cursorPage = ref(1)
const cursorHasMore = ref(false)
const cursorPageStarts = ref<CursorPageStart[]>([])

const moduleKey = computed(() => route.meta.inventoryModule as InventoryModuleKey)
const config = computed(() => inventoryConfigs[moduleKey.value] as InventoryModuleConfig)
const isAdmin = computed(() => userStore.roleId === 1)
const canCreate = computed(() => Boolean(config.value.canCreate))
const isLogModule = computed(() => moduleKey.value === 'logs')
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
const stocktakeRules = computed<FormRules>(() => ({
  warehouseId: [{ required: true, message: '请选择盘点仓库', trigger: 'change' }]
}))
const transferRules = computed<FormRules>(() => ({
  sourceWarehouseId: [{ required: true, message: '请选择调出仓库', trigger: 'change' }],
  targetWarehouseId: [{ required: true, message: '请选择调入仓库', trigger: 'change' }]
}))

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

function buildCursorParams(cursor: Pick<CursorPageQuery, 'lastCreateTime' | 'lastId'>): CursorPageQuery {
  const params = Object.fromEntries(Object.entries(query).filter(([key, value]) => key !== 'page' && value !== '' && value !== undefined && value !== null)) as CursorPageQuery
  return { ...params, lastCreateTime: cursor.lastCreateTime, lastId: cursor.lastId }
}

function buildCursorFilterSignature() {
  return JSON.stringify(Object.entries(query).filter(([key, value]) => key !== 'page' && value !== '' && value !== undefined && value !== null).sort(([left], [right]) => left.localeCompare(right)))
}

function resetCursorPagination() {
  cursorRequestVersion += 1
  cursorPage.value = 1
  cursorHasMore.value = false
  cursorPageStarts.value = [{ filterSignature: buildCursorFilterSignature() }]
}

async function loadCursorPage(page: number) {
  const cursor = cursorPageStarts.value[page - 1]
  if (!cursor) return
  if (cursor.filterSignature !== buildCursorFilterSignature()) {
    resetCursorPagination()
    await loadCursorPage(1)
    return
  }
  const requestVersion = ++cursorRequestVersion
  loading.value = true
  try {
    const data = await inventoryApi.logsCursor(buildCursorParams(cursor))
    if (requestVersion !== cursorRequestVersion || !isLogModule.value) return
    records.value = data.records || []
    cursorHasMore.value = data.hasMore
    cursorPageStarts.value = cursorPageStarts.value.slice(0, page)
    if (data.hasMore && data.nextCreateTime && data.nextId) cursorPageStarts.value.push({ lastCreateTime: data.nextCreateTime, lastId: data.nextId, filterSignature: cursor.filterSignature })
    cursorPage.value = page
  } finally {
    if (requestVersion === cursorRequestVersion) loading.value = false
  }
}

async function loadData(): Promise<boolean> {
  if (isLogModule.value) {
    if (!cursorPageStarts.value.length) resetCursorPagination()
    await loadCursorPage(cursorPage.value)
    return true
  }
  const requestVersion = ++cursorRequestVersion
  const pageApi = config.value.api.page
  if (!pageApi) return false
  loading.value = true
  try {
    const data = await pageApi(buildParams())
    if (requestVersion !== cursorRequestVersion || isLogModule.value) return true
    records.value = data.records || []
    hasMore.value = data.hasMore
    return true
  } catch {
    if (requestVersion !== cursorRequestVersion) return true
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
  if (isLogModule.value) {
    resetCursorPagination()
    loadCursorPage(1)
    return
  }
  query.page = 1
  loadData()
}

function resetSearch() {
  resetQueryFields()
  if (isLogModule.value) {
    resetCursorPagination()
    loadCursorPage(1)
    return
  }
  loadData()
}

function previousCursorPage() {
  if (cursorPage.value > 1) loadCursorPage(cursorPage.value - 1)
}

function nextCursorPage() {
  if (cursorHasMore.value) loadCursorPage(cursorPage.value + 1)
}

function refreshCursorFirstPage() {
  resetCursorPagination()
  loadCursorPage(1)
}

function changeCursorPageSize() {
  resetCursorPagination()
  loadCursorPage(1)
}

async function showDetail(row: BaseRecord) {
  detailVisible.value = true
  detailRecord.value = row

  if (!config.value.api.detail || !row.id) {
    return
  }

  detailLoading.value = true

  try {
    detailRecord.value = await config.value.api.detail(row.id)
  } finally {
    detailLoading.value = false
  }
}

async function openThreshold(row?: BaseRecord) {
  thresholdForm.warehouseInventoryId = row?.id as string | number | undefined
  thresholdForm.minQuantity = undefined
  thresholdForm.maxQuantity = undefined
  if (row?.id) {
    const detail = await inventoryApi.detail(row.id as string | number)
    thresholdForm.minQuantity = detail.minWarningQuantity === undefined || detail.minWarningQuantity === null ? undefined : Number(detail.minWarningQuantity)
    thresholdForm.maxQuantity = detail.maxWarningQuantity === undefined || detail.maxWarningQuantity === null ? undefined : Number(detail.maxWarningQuantity)
  }

  thresholdVisible.value = true
}

async function submitThreshold() {
  if (!thresholdForm.warehouseInventoryId) {
    ElMessage.warning('请选择需要设置阈值的库存')
    return
  }

  saving.value = true

  try {
    await inventoryApi.setThreshold(thresholdForm)
    ElMessage.success('安全库存阈值已保存')
    thresholdVisible.value = false
    loadData()
  } finally {
    saving.value = false
  }
}

function resetStocktakeForm() {
  stocktakeIdempotencyKey.value = createIdempotencyKey()
  stocktakeForm.warehouseId = undefined
  stocktakeForm.countType = 'PARTIAL'
  stocktakeForm.remark = ''
  stocktakeForm.items = [{ warehouseInventoryId: undefined, actualQuantity: undefined, remark: '' }]
}

function openStocktake() {
  resetStocktakeForm()
  stocktakeVisible.value = true
}

function addStocktakeItem() {
  stocktakeForm.items.push({ warehouseInventoryId: undefined, actualQuantity: undefined, remark: '' })
}

function removeStocktakeItem(index: number) {
  stocktakeForm.items.splice(index, 1)
}

async function selectStocktakeCandidate(index: number, warehouseInventoryId: string | number) {
  const detail = await inventoryApi.stocktakeCandidateDetail(warehouseInventoryId)
  stocktakeForm.items[index].warehouseInventoryId = warehouseInventoryId
  stocktakeForm.items[index].actualQuantity = Number(detail.systemQuantity || 0)
  candidates.value = [detail, ...candidates.value.filter((item) => item.warehouseInventoryId !== warehouseInventoryId)]
}

async function submitStocktake() {
  await mainFormRef.value?.validate()

  if (!stocktakeForm.items.length) {
    ElMessage.warning('请至少添加一条盘点明细')
    return
  }

  saving.value = true

  try {
    await inventoryApi.createStocktake(stocktakeForm, stocktakeIdempotencyKey.value ||= createIdempotencyKey())
    stocktakeIdempotencyKey.value = undefined
    ElMessage.success('盘点单已创建')
    stocktakeVisible.value = false
    loadData()
  } finally {
    saving.value = false
  }
}

function openApprove(row: BaseRecord, action: 'APPROVE' | 'REJECT') {
  currentRow.value = row
  approveForm.action = action
  approveForm.remark = ''
  approveVisible.value = true
}

async function submitApprove() {
  if (!currentRow.value?.id) {
    return
  }

  await inventoryApi.approveStocktake(currentRow.value.id, approveForm.action, approveForm.remark)
  ElMessage.success(approveForm.action === 'APPROVE' ? '盘点单已审核通过' : '盘点单已驳回')
  approveVisible.value = false
  loadData()
}

function resetTransferForm() {
  transferIdempotencyKey.value = createIdempotencyKey()
  transferForm.sourceWarehouseId = undefined
  transferForm.targetWarehouseId = undefined
  transferForm.remark = ''
  transferForm.items = [{ skuId: undefined, batchId: undefined, quantity: undefined, remark: '' }]
}

function openTransfer() {
  resetTransferForm()
  transferVisible.value = true
}

function addTransferItem() {
  transferForm.items.push({ skuId: undefined, batchId: undefined, quantity: undefined, remark: '' })
}

function removeTransferItem(index: number) {
  transferForm.items.splice(index, 1)
}

async function submitTransfer() {
  await mainFormRef.value?.validate()

  if (!transferForm.items.length) {
    ElMessage.warning('请至少添加一条调拨明细')
    return
  }

  saving.value = true

  try {
    await transferApi.createOutbound(transferForm, transferIdempotencyKey.value ||= createIdempotencyKey())
    transferIdempotencyKey.value = undefined
    ElMessage.success('调拨出库已创建')
    transferVisible.value = false
    loadData()
  } finally {
    saving.value = false
  }
}

function openTransferReceipt(row?: BaseRecord) {
  transferReceiptForm.transferOrderId = (row?.id as string | number | undefined) || undefined
  transferReceiptForm.remark = ''
  transferReceiptVisible.value = true
}

async function submitTransferReceipt() {
  if (!transferReceiptForm.transferOrderId) {
    ElMessage.warning('请选择待入库调拨单')
    return
  }

  await transferApi.createReceipt(transferReceiptForm.transferOrderId, transferReceiptForm.remark)
  ElMessage.success('调拨入库已完成')
  transferReceiptVisible.value = false
  loadData()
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

async function searchBatches(keyword: string) {
  optionLoading.value = true

  try {
    const data = await inventoryApi.batches({ keyword, page: 1, pageSize: 20 })
    batches.value = data.records || []
  } finally {
    optionLoading.value = false
  }
}

async function searchCandidates(keyword: string) {
  if (!stocktakeForm.warehouseId) {
    ElMessage.warning('请先选择盘点仓库')
    return
  }

  optionLoading.value = true

  try {
    const data = await inventoryApi.searchStocktakeCandidates({
      warehouseId: stocktakeForm.warehouseId,
      keyword,
      page: 1,
      pageSize: 20
    })
    candidates.value = data.records || []
  } finally {
    optionLoading.value = false
  }
}

async function searchPendingTransfers(keyword: string) {
  optionLoading.value = true

  try {
    const data = await transferApi.pendingReceipt({ keyword, page: 1, pageSize: 20 })
    pendingTransfers.value = data.records || []
  } finally {
    optionLoading.value = false
  }
}

function resetModule() {
  resetQueryFields()
  resetCursorPagination()
  records.value = []
  detailRecord.value = null
  hasMore.value = false
  loadData()
}

watch(() => route.meta.inventoryModule, resetModule)
onMounted(loadData)
</script>

<template>
  <div class="page">
    <div class="page-header">
      <div>
        <h1>{{ config.title }}</h1>
        <p>{{ config.description }}</p>
      </div>
      <div class="page-actions">
        <el-button v-if="moduleKey === 'stocktakes' && canCreate" type="primary" :icon="Plus" @click="openStocktake">新增盘点</el-button>
        <el-button v-if="moduleKey === 'transfers' && canCreate" type="primary" :icon="Plus" @click="openTransfer">调拨出库</el-button>
        <el-button v-if="moduleKey === 'transfers'" @click="openTransferReceipt()">调拨入库</el-button>
      </div>
    </div>

    <el-card shadow="never" class="section-card">
      <el-form class="filter-form" :model="query" label-width="90px">
        <el-form-item v-if="config.searchFields.includes('keyword')" label="关键词">
          <el-input v-model="query.keyword" clearable placeholder="输入关键词搜索" @keyup.enter="search" />
        </el-form-item>
        <el-form-item v-if="config.searchFields.includes('warehouseId')" label="仓库">
          <el-select v-model="query.warehouseId" filterable remote clearable placeholder="搜索仓库" :remote-method="searchWarehouses" :loading="optionLoading">
            <el-option v-for="warehouse in warehouses" :key="warehouse.id" :label="warehouse.warehouseName as string" :value="warehouse.id" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="config.searchFields.includes('sourceWarehouseId')" label="调出仓库">
          <el-select v-model="query.sourceWarehouseId" filterable remote clearable placeholder="搜索调出仓库" :remote-method="searchWarehouses" :loading="optionLoading">
            <el-option v-for="warehouse in warehouses" :key="warehouse.id" :label="warehouse.warehouseName as string" :value="warehouse.id" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="config.searchFields.includes('targetWarehouseId')" label="调入仓库">
          <el-select v-model="query.targetWarehouseId" filterable remote clearable placeholder="搜索调入仓库" :remote-method="searchWarehouses" :loading="optionLoading">
            <el-option v-for="warehouse in warehouses" :key="warehouse.id" :label="warehouse.warehouseName as string" :value="warehouse.id" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="config.searchFields.includes('skuId')" label="SKU">
          <el-select v-model="query.skuId" filterable remote clearable placeholder="搜索 SKU" :remote-method="searchSkus" :loading="optionLoading">
            <el-option v-for="sku in skus" :key="sku.id" :label="`${sku.skuName || ''} ${sku.spec || ''}`" :value="sku.id" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="config.searchFields.includes('batchNo')" label="批次号">
          <el-input v-model="query.batchNo" clearable placeholder="输入批次号" />
        </el-form-item>
        <el-form-item v-if="config.searchFields.includes('alertType')" label="预警类型">
          <el-select v-model="query.alertType" clearable placeholder="请选择预警类型">
            <el-option label="低库存" value="LOW" />
            <el-option label="高库存" value="HIGH" />
            <el-option label="临期" value="EXPIRING" />
            <el-option label="已过期" value="EXPIRED" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="config.searchFields.includes('countStatus')" label="盘点状态">
          <el-select v-model="query.countStatus" clearable placeholder="请选择盘点状态">
            <el-option label="待审核" value="PENDING" />
            <el-option label="已通过" value="APPROVED" />
            <el-option label="已驳回" value="REJECTED" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="config.searchFields.includes('transferStatus')" label="调拨状态">
          <el-select v-model="query.transferStatus" clearable placeholder="请选择调拨状态">
            <el-option label="待入库" value="PENDING_RECEIPT" />
            <el-option label="已完成" value="COMPLETED" />
            <el-option label="已取消" value="CANCELLED" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="config.searchFields.includes('changeType')" label="变动类型">
          <el-select v-model="query.changeType" clearable placeholder="请选择变动类型">
            <el-option label="采购入库" value="PURCHASE_IN" />
            <el-option label="销售冻结" value="SALES_FREEZE" />
            <el-option label="销售出库" value="SALES_OUT" />
            <el-option label="销售解冻" value="SALES_UNFREEZE" />
            <el-option label="调拨入库" value="TRANSFER_IN" />
            <el-option label="调拨出库" value="TRANSFER_OUT" />
            <el-option label="盘点调整" value="ADJUSTMENT" />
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
        <el-table-column v-for="column in config.tableColumns" :key="column" :prop="column" :label="getFieldLabel(column)" min-width="130">
          <template #default="{ row }">{{ formatFieldValue(row[column], column) }}</template>
        </el-table-column>
        <el-table-column label="操作" fixed="right" width="260">
          <template #default="{ row }">
            <el-button link type="primary" @click="showDetail(row)">查看详情</el-button>
            <el-button v-if="moduleKey === 'list'" link type="primary" @click="openThreshold(row)">设置阈值</el-button>
            <el-button v-if="moduleKey === 'stocktakes' && isAdmin && row.countStatus === 'PENDING'" link type="primary" @click="openApprove(row, 'APPROVE')">通过</el-button>
            <el-button v-if="moduleKey === 'stocktakes' && isAdmin && row.countStatus === 'PENDING'" link type="warning" @click="openApprove(row, 'REJECT')">驳回</el-button>
            <el-button v-if="moduleKey === 'transfers' && row.transferStatus === 'PENDING_RECEIPT'" link type="primary" @click="openTransferReceipt(row)">入库</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-empty v-if="!loading && records.length === 0" description="暂无数据" />
      <div class="pagination-row">
        <template v-if="isLogModule">
          <el-button :disabled="loading || cursorPage === 1" @click="previousCursorPage">上一页</el-button>
          <span>第 {{ cursorPage }} 页</span>
          <el-button :disabled="loading || !cursorHasMore" @click="nextCursorPage">下一页</el-button>
          <el-select v-model="query.pageSize as number" class="page-size-select" @change="changeCursorPageSize">
            <el-option :value="20" label="20 条/页" />
            <el-option :value="50" label="50 条/页" />
            <el-option :value="100" label="100 条/页" />
          </el-select>
          <el-button :icon="Refresh" @click="refreshCursorFirstPage">刷新首页</el-button>
        </template>
        <NoCountPagination v-else :current="Number(query.page)" :size="Number(query.pageSize)" :has-more="hasMore" :loading="loading" @page-change="changePage" @size-change="changePageSize" />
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

    <el-dialog v-model="thresholdVisible" title="设置安全库存阈值" width="520px">
      <el-form :model="thresholdForm" label-width="110px">
        <el-form-item label="最低库存"><el-input-number v-model="thresholdForm.minQuantity" :min="0" class="full-select" /></el-form-item>
        <el-form-item label="最高库存"><el-input-number v-model="thresholdForm.maxQuantity" :min="0" class="full-select" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="thresholdVisible = false">取消</el-button><el-button type="primary" :loading="saving" @click="submitThreshold">保存</el-button></template>
    </el-dialog>

    <el-drawer v-model="stocktakeVisible" title="新增盘点" size="860px">
      <el-form ref="mainFormRef" :model="stocktakeForm" :rules="stocktakeRules" label-width="96px">
        <el-form-item label="盘点仓库" prop="warehouseId">
          <el-select v-model="stocktakeForm.warehouseId" filterable remote placeholder="搜索仓库" :remote-method="searchWarehouses" :loading="optionLoading" class="full-select">
            <el-option v-for="warehouse in warehouses" :key="warehouse.id" :label="warehouse.warehouseName as string" :value="warehouse.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="盘点类型">
          <el-select v-model="stocktakeForm.countType" class="full-select">
            <el-option label="部分盘点" value="PARTIAL" />
            <el-option label="全量盘点" value="FULL" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="stocktakeForm.remark" type="textarea" :rows="3" /></el-form-item>
        <div class="form-section-title">盘点明细</div>
        <el-table :data="stocktakeForm.items" border class="nested-table">
          <el-table-column label="库存商品" min-width="260">
            <template #default="{ row, $index }">
              <el-select v-model="row.warehouseInventoryId" filterable remote placeholder="搜索库存商品" :remote-method="searchCandidates" :loading="optionLoading" @change="selectStocktakeCandidate($index, row.warehouseInventoryId)">
                <el-option v-for="item in candidates" :key="item.warehouseInventoryId" :label="`${item.skuName || ''} ${item.spec || ''} ${item.batchNo || ''}`" :value="item.warehouseInventoryId" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="实盘数量" width="160"><template #default="{ row }"><el-input-number v-model="row.actualQuantity" :min="0" /></template></el-table-column>
          <el-table-column label="备注" min-width="180"><template #default="{ row }"><el-input v-model="row.remark" /></template></el-table-column>
          <el-table-column label="操作" width="90"><template #default="{ $index }"><el-button link type="danger" @click="removeStocktakeItem($index)">删除</el-button></template></el-table-column>
        </el-table>
        <el-button class="table-add-button" @click="addStocktakeItem">添加明细</el-button>
      </el-form>
      <template #footer><el-button @click="stocktakeVisible = false">取消</el-button><el-button type="primary" :loading="saving" @click="submitStocktake">保存</el-button></template>
    </el-drawer>

    <el-dialog v-model="approveVisible" :title="approveForm.action === 'APPROVE' ? '审核通过盘点单' : '驳回盘点单'" width="460px">
      <el-input v-model="approveForm.remark" type="textarea" :rows="4" placeholder="填写审核备注" />
      <template #footer><el-button @click="approveVisible = false">取消</el-button><el-button type="primary" @click="submitApprove">确认</el-button></template>
    </el-dialog>

    <el-drawer v-model="transferVisible" title="调拨出库" size="860px">
      <el-form ref="mainFormRef" :model="transferForm" :rules="transferRules" label-width="96px">
        <el-form-item label="调出仓库" prop="sourceWarehouseId">
          <el-select v-model="transferForm.sourceWarehouseId" filterable remote placeholder="搜索调出仓库" :remote-method="searchWarehouses" :loading="optionLoading" class="full-select">
            <el-option v-for="warehouse in warehouses" :key="warehouse.id" :label="warehouse.warehouseName as string" :value="warehouse.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="调入仓库" prop="targetWarehouseId">
          <el-select v-model="transferForm.targetWarehouseId" filterable remote placeholder="搜索调入仓库" :remote-method="searchWarehouses" :loading="optionLoading" class="full-select">
            <el-option v-for="warehouse in warehouses" :key="warehouse.id" :label="warehouse.warehouseName as string" :value="warehouse.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="transferForm.remark" type="textarea" :rows="3" /></el-form-item>
        <div class="form-section-title">调拨明细</div>
        <el-table :data="transferForm.items" border class="nested-table">
          <el-table-column label="SKU" min-width="220">
            <template #default="{ row }">
              <el-select v-model="row.skuId" filterable remote placeholder="搜索 SKU" :remote-method="searchSkus" :loading="optionLoading">
                <el-option v-for="sku in skus" :key="sku.id" :label="`${sku.skuName || ''} ${sku.spec || ''}`" :value="sku.id" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="批次" min-width="220">
            <template #default="{ row }">
              <el-select v-model="row.batchId" filterable remote placeholder="搜索批次" :remote-method="searchBatches" :loading="optionLoading">
                <el-option v-for="batch in batches" :key="batch.id" :label="`${batch.batchNo || ''} ${batch.skuName || ''}`" :value="batch.id" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="调拨数量" width="160"><template #default="{ row }"><el-input-number v-model="row.quantity" :min="0" /></template></el-table-column>
          <el-table-column label="备注" min-width="180"><template #default="{ row }"><el-input v-model="row.remark" /></template></el-table-column>
          <el-table-column label="操作" width="90"><template #default="{ $index }"><el-button link type="danger" @click="removeTransferItem($index)">删除</el-button></template></el-table-column>
        </el-table>
        <el-button class="table-add-button" @click="addTransferItem">添加明细</el-button>
      </el-form>
      <template #footer><el-button @click="transferVisible = false">取消</el-button><el-button type="primary" :loading="saving" @click="submitTransfer">保存</el-button></template>
    </el-drawer>

    <el-dialog v-model="transferReceiptVisible" title="调拨入库" width="520px">
      <el-form :model="transferReceiptForm" label-width="110px">
        <el-form-item label="调拨单">
          <el-select v-model="transferReceiptForm.transferOrderId" filterable remote clearable placeholder="搜索待入库调拨单" :remote-method="searchPendingTransfers" :loading="optionLoading" class="full-select">
            <el-option v-for="item in pendingTransfers" :key="item.id" :label="`${item.transferNo || ''} ${item.targetWarehouseName || ''}`" :value="item.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="transferReceiptForm.remark" type="textarea" :rows="3" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="transferReceiptVisible = false">取消</el-button><el-button type="primary" @click="submitTransferReceipt">确认入库</el-button></template>
    </el-dialog>
  </div>
</template>
