import { contractApi, outboundNoteApi, salesOrderApi } from '@/api/sales'
import type { BaseRecord } from '@/api/baseData'
import type { PageQuery } from '@/types/api'

export type SalesModuleKey = 'orders' | 'contracts' | 'outboundNotes' | 'customerQuotations' | 'customerOrders' | 'customerContracts'

export interface SalesModuleConfig {
  key: SalesModuleKey
  title: string
  description: string
  searchFields: string[]
  tableColumns: string[]
  detailFields: string[]
  itemField?: string
  itemColumns?: string[]
  canCreate?: boolean
  api: {
    page: (params: PageQuery) => Promise<{ records: BaseRecord[]; current: number | string; size: number | string; hasMore: boolean }>
    detail: (id: string | number) => Promise<BaseRecord>
    remove?: (id: string | number) => Promise<unknown>
  }
}

const orderConfig: SalesModuleConfig = {
  key: 'orders',
  title: '销售订单',
  description: '管理销售报价、客户确认、合同流转、取消和签收。',
  searchFields: ['keyword', 'merchantId', 'orderStatus', 'startDate', 'endDate'],
  tableColumns: ['orderNo', 'merchantName', 'totalAmount', 'orderStatus'],
  detailFields: [
    'orderNo',
    'merchantName',
    'totalAmount',
    'validUntil',
    'paymentTerms',
    'orderStatus',
    'createUserName',
    'responsibleName',
    'remark',
    'createTime',
    'updateTime'
  ],
  itemField: 'items',
  itemColumns: ['skuCode', 'skuName', 'spec', 'unit', 'quantity', 'unitPrice', 'subtotal', 'remark'],
  canCreate: false,
  api: {
    page: salesOrderApi.page,
    detail: salesOrderApi.detail
  }
}

const contractConfig: SalesModuleConfig = {
  key: 'contracts',
  title: '合同管理',
  description: '基于已确认的销售订单创建合同，并处理发送、签字和拒绝流程。',
  searchFields: ['keyword', 'merchantId', 'contractStatus'],
  tableColumns: ['contractNo', 'contractName', 'merchantName', 'totalAmount', 'contractStatus', 'salesOrderNo'],
  detailFields: [
    'contractNo',
    'contractName',
    'merchantName',
    'totalAmount',
    'effectiveDate',
    'expiryDate',
    'contractStatus',
    'salesOrderNo',
    'contactUserName',
    'createUserName',
    'remark',
    'createTime',
    'updateTime'
  ],
  canCreate: true,
  api: {
    page: contractApi.page,
    detail: contractApi.detail
  }
}

const outboundConfig: SalesModuleConfig = {
  key: 'outboundNotes',
  title: '出库单',
  description: '创建、编辑、提交和确认销售出库或其他出库单。',
  searchFields: ['keyword', 'warehouseId', 'outboundType', 'outboundStatus', 'startDate', 'endDate'],
  tableColumns: ['outboundNo', 'warehouseName', 'outboundType', 'outboundStatus'],
  detailFields: [
    'outboundNo',
    'sourceType',
    'warehouseName',
    'outboundType',
    'outboundStatus',
    'createUserName',
    'shipUserName',
    'shipTime',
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
    'batchNo',
    'plannedQuantity',
    'actualQuantity',
    'unitCost',
    'costAmount',
    'remark'
  ],
  canCreate: true,
  api: {
    page: outboundNoteApi.page,
    detail: outboundNoteApi.detail,
    remove: outboundNoteApi.remove
  }
}

export const salesConfigs: Record<SalesModuleKey, SalesModuleConfig> = {
  orders: orderConfig,
  contracts: contractConfig,
  outboundNotes: outboundConfig,
  customerQuotations: {
    ...orderConfig,
    key: 'customerQuotations',
    title: '我的报价',
    description: '查看商户报价记录，并确认或拒绝销售报价。',
    searchFields: ['keyword', 'quoteStatus'],
    tableColumns: ['orderNo', 'merchantName', 'totalAmount', 'quoteDisplayStatus'],
    canCreate: false,
    api: {
      page: salesOrderApi.myQuotations,
      detail: salesOrderApi.detail
    }
  },
  customerOrders: {
    ...orderConfig,
    key: 'customerOrders',
    title: '我的订单',
    description: '查看当前商户销售订单进度，并对已发货订单签收。',
    searchFields: ['keyword', 'orderStatus', 'startDate', 'endDate'],
    tableColumns: ['orderNo', 'merchantName', 'totalAmount', 'orderStatus'],
    canCreate: false
  },
  customerContracts: {
    ...contractConfig,
    key: 'customerContracts',
    title: '我的合同',
    description: '查看商户合同并完成签字或拒绝。',
    searchFields: ['keyword', 'customerContractStatus'],
    tableColumns: ['contractNo', 'contractName', 'merchantName', 'totalAmount', 'contractStatus', 'salesOrderNo'],
    canCreate: false
  }
}
