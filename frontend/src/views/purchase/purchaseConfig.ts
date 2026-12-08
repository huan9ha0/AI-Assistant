import { purchaseOrderApi, receiptNoteApi, settlementApi } from '@/api/purchase'
import type { BaseRecord } from '@/api/baseData'
import type { PageQuery } from '@/types/api'

export type PurchaseModuleKey = 'orders' | 'receipts' | 'settlements'

export interface PurchaseModuleConfig {
  key: PurchaseModuleKey
  title: string
  description: string
  addTitle: string
  searchFields: string[]
  tableColumns: string[]
  detailFields: string[]
  itemField: string
  itemColumns: string[]
  api: {
    page: (params: PageQuery) => Promise<{ records: BaseRecord[]; current: number | string; size: number | string; hasMore: boolean }>
    detail: (id: string | number) => Promise<BaseRecord>
    remove?: (id: string | number) => Promise<unknown>
  }
}

export const purchaseConfigs: Record<PurchaseModuleKey, PurchaseModuleConfig> = {
  orders: {
    key: 'orders',
    title: '采购订单',
    description: '管理采购下单、编辑、取消、删除和待入库明细。',
    addTitle: '新增采购订单',
    searchFields: ['keyword', 'supplierId', 'orderStatus', 'startDate', 'endDate'],
    tableColumns: ['orderNo', 'supplierName', 'totalAmount', 'orderStatus'],
    detailFields: [
      'orderNo',
      'supplierName',
      'totalAmount',
      'orderStatus',
      'deliveryDate',
      'createUserName',
      'remark',
      'createTime',
      'updateTime'
    ],
    itemField: 'items',
    itemColumns: ['skuCode', 'skuName', 'spec', 'unit', 'quantity', 'unitPrice', 'subtotal', 'remark'],
    api: {
      page: purchaseOrderApi.page,
      detail: purchaseOrderApi.detail,
      remove: purchaseOrderApi.remove
    }
  },
  receipts: {
    key: 'receipts',
    title: '收货单',
    description: '管理采购入库单、质检验收和入库明细。',
    addTitle: '新增收货单',
    searchFields: ['keyword', 'supplierId', 'warehouseId', 'inspectionStatus', 'startDate', 'endDate'],
    tableColumns: ['receiptNo', 'warehouseName', 'supplierName', 'purchaseOrderNo', 'inspectionStatus'],
    detailFields: [
      'receiptNo',
      'purchaseOrderNo',
      'warehouseName',
      'supplierName',
      'receiptType',
      'inspectionStatus',
      'inspectorName',
      'inspectionTime',
      'createUserName',
      'remark',
      'createTime',
      'updateTime'
    ],
    itemField: 'items',
    itemColumns: [
      'skuCode',
      'productName',
      'skuName',
      'spec',
      'unit',
      'quantity',
      'unitPrice',
      'subtotal',
      'batchNo',
      'productionDate',
      'expiryDate',
      'passedQuantity',
      'failedQuantity',
      'inspectionResult',
      'inspectionRemark'
    ],
    api: {
      page: receiptNoteApi.page,
      detail: receiptNoteApi.detail,
      remove: receiptNoteApi.remove
    }
  },
  settlements: {
    key: 'settlements',
    title: '采购结算',
    description: '管理采购对账、确认对账、付款记录和结算详情。',
    addTitle: '新增结算',
    searchFields: ['keyword', 'supplierId', 'settlementStatus'],
    tableColumns: ['settlementNo', 'purchaseOrderNo', 'supplierName', 'totalUnpaidAmount', 'settlementStatus', 'paymentStatus'],
    detailFields: [
      'settlementNo',
      'purchaseOrderNo',
      'supplierName',
      'totalOrderAmount',
      'totalReceivedAmount',
      'payableAmount',
      'totalPaidAmount',
      'totalUnpaidAmount',
      'settlementStatus',
      'paymentStatus',
      'remark',
      'createTime',
      'updateTime'
    ],
    itemField: 'paymentRecords',
    itemColumns: ['paymentAmount', 'paymentTime', 'paymentMethod', 'operatorName', 'remark', 'createTime'],
    api: {
      page: settlementApi.page,
      detail: settlementApi.detail,
      remove: settlementApi.remove
    }
  }
}
