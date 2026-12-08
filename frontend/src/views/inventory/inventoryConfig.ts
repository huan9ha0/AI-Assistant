import { inventoryApi, transferApi } from '@/api/inventory'
import type { BaseRecord } from '@/api/baseData'
import type { PageQuery } from '@/types/api'

export type InventoryModuleKey = 'list' | 'batches' | 'alerts' | 'stocktakes' | 'transfers' | 'logs'

export interface InventoryModuleConfig {
  key: InventoryModuleKey
  title: string
  description: string
  searchFields: string[]
  tableColumns: string[]
  detailFields: string[]
  itemField?: string
  itemColumns?: string[]
  canCreate?: boolean
  api: {
    page?: (params: PageQuery) => Promise<{ records: BaseRecord[]; current: number | string; size: number | string; hasMore: boolean }>
    detail?: (id: string | number) => Promise<BaseRecord>
  }
}

export const inventoryConfigs: Record<InventoryModuleKey, InventoryModuleConfig> = {
  list: {
    key: 'list',
    title: '库存查询',
    description: '按仓库、SKU 和批次查看当前可用库存。',
    searchFields: ['keyword', 'warehouseId', 'skuId', 'batchNo'],
    tableColumns: [
      'warehouseName',
      'skuName',
      'availableQuantity',
      'batchNo'
    ],
    detailFields: [
      'warehouseName',
      'skuCode',
      'skuName',
      'spec',
      'unit',
      'quantity',
      'lockedQuantity',
      'availableQuantity',
      'batchNo',
      'minWarningQuantity',
      'maxWarningQuantity'
    ],
    api: {
      page: inventoryApi.page,
      detail: inventoryApi.detail
    }
  },
  batches: {
    key: 'batches',
    title: '批次库存',
    description: '查看 SKU 批次维度的库存数量、可用数量和有效日期。',
    searchFields: ['keyword', 'skuId'],
    tableColumns: ['skuCode', 'skuName', 'batchNo', 'expiryDate', 'totalQuantity', 'lockedQuantity', 'availableQuantity'],
    detailFields: ['skuCode', 'skuName', 'batchNo', 'expiryDate', 'totalQuantity', 'lockedQuantity', 'availableQuantity'],
    api: {
      page: inventoryApi.batches
    }
  },
  alerts: {
    key: 'alerts',
    title: '库存预警',
    description: '按仓库和 SKU 汇总可用量，查看低库存或高库存预警，辅助补货和调拨分析。',
    searchFields: ['alertType'],
    tableColumns: [
      'warehouseName',
      'skuCode',
      'skuName',
      'spec',
      'unit',
      'availableQuantity',
      'minQuantity',
      'maxQuantity',
      'alertType'
    ],
    detailFields: [
      'warehouseName',
      'skuCode',
      'skuName',
      'spec',
      'unit',
      'availableQuantity',
      'minQuantity',
      'maxQuantity',
      'alertType'
    ],
    api: {
      page: inventoryApi.alerts
    }
  },
  stocktakes: {
    key: 'stocktakes',
    title: '库存盘点',
    description: '创建盘点单、记录实盘数量，并由管理员审核后调整库存。',
    searchFields: ['warehouseId', 'countStatus', 'startDate', 'endDate'],
    tableColumns: ['countNo', 'warehouseName', 'countStatus', 'totalDiffQuantity'],
    detailFields: [
      'countNo',
      'warehouseName',
      'countType',
      'countStatus',
      'totalDiffQuantity',
      'createUserName',
      'approveUserName',
      'remark',
      'createTime'
    ],
    itemField: 'items',
    itemColumns: ['skuName', 'spec', 'unit', 'batchNo', 'systemQuantity', 'actualQuantity', 'diffQuantity', 'remark'],
    canCreate: true,
    api: {
      page: inventoryApi.stocktakes,
      detail: inventoryApi.stocktakeDetail
    }
  },
  transfers: {
    key: 'transfers',
    title: '调拨管理',
    description: '创建仓库间调拨出库，跟踪调拨状态，并处理待入库调拨单。',
    searchFields: ['keyword', 'sourceWarehouseId', 'targetWarehouseId', 'transferStatus', 'startDate', 'endDate'],
    tableColumns: [
      'transferNo',
      'outboundNo',
      'receiptNo',
      'sourceWarehouseName',
      'targetWarehouseName',
      'transferStatus',
      'totalQuantity'
    ],
    detailFields: [
      'transferNo',
      'outboundNo',
      'receiptNo',
      'sourceWarehouseName',
      'targetWarehouseName',
      'transferStatus',
      'createUserName',
      'remark',
      'createTime',
      'completeTime'
    ],
    itemField: 'items',
    itemColumns: [
      'skuCode',
      'productName',
      'skuName',
      'spec',
      'unit',
      'batchNo',
      'outboundQuantity',
      'receivedQuantity',
      'remainingQuantity',
      'unitCost'
    ],
    canCreate: true,
    api: {
      page: transferApi.page,
      detail: transferApi.detail
    }
  },
  logs: {
    key: 'logs',
    title: '库存日志',
    description: '查看库存数量变动流水。',
    searchFields: ['warehouseId', 'skuId', 'changeType', 'startDate', 'endDate'],
    tableColumns: ['warehouseName', 'skuCode', 'skuName', 'batchNo', 'changeType', 'changeQuantity', 'createTime'],
    detailFields: ['warehouseName', 'skuCode', 'skuName', 'batchNo', 'changeType', 'changeQuantity', 'createTime'],
    api: {}
  }
}
