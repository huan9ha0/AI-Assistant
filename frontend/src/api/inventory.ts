import request from '@/api/request'
import type { BaseRecord } from '@/api/baseData'
import type { CursorPageQuery, CursorPageResult, PageQuery, PageResult } from '@/types/api'

type ApiId = string | number

export interface ThresholdForm {
  warehouseInventoryId?: ApiId
  minQuantity?: number
  maxQuantity?: number
}

export interface StocktakeItemForm {
  warehouseInventoryId?: ApiId
  actualQuantity?: number
  remark?: string
}

export interface StocktakeForm {
  warehouseId?: ApiId
  countType?: string
  remark?: string
  items: StocktakeItemForm[]
}

export interface TransferOutboundItemForm {
  skuId?: ApiId
  batchId?: ApiId
  quantity?: number
  remark?: string
}

export interface TransferOutboundForm {
  sourceWarehouseId?: ApiId
  targetWarehouseId?: ApiId
  remark?: string
  items: TransferOutboundItemForm[]
}

export const inventoryApi = {
  page(params: PageQuery) {
    return request.get<PageResult<BaseRecord>, PageResult<BaseRecord>>('/api/inventory', { params })
  },
  detail(id: ApiId) {
    return request.get<BaseRecord, BaseRecord>(`/api/inventory/detail/${id}`)
  },
  batches(params: PageQuery) {
    return request.get<PageResult<BaseRecord>, PageResult<BaseRecord>>('/api/inventory/batches', { params })
  },
  alerts(params: PageQuery) {
    return request.get<PageResult<BaseRecord>, PageResult<BaseRecord>>('/api/inventory/alerts', { params })
  },
  logsCursor(params: CursorPageQuery) {
    return request.get<CursorPageResult<BaseRecord>, CursorPageResult<BaseRecord>>('/api/inventory/logs/cursor', { params })
  },
  setThreshold(data: ThresholdForm) {
    return request.put<BaseRecord, BaseRecord>('/api/inventory/threshold', data)
  },
  stocktakes(params: PageQuery) {
    return request.get<PageResult<BaseRecord>, PageResult<BaseRecord>>('/api/inventory/counts', { params })
  },
  stocktakeDetail(id: ApiId) {
    return request.get<BaseRecord, BaseRecord>(`/api/inventory/counts/${id}`)
  },
  searchStocktakeCandidates(params: PageQuery & { warehouseId?: ApiId }) {
    return request.get<PageResult<BaseRecord>, PageResult<BaseRecord>>('/api/inventory/stocktake-candidates/search', {
      params
    })
  },
  stocktakeCandidateDetail(warehouseInventoryId: ApiId) {
    return request.get<BaseRecord, BaseRecord>(`/api/inventory/stocktake-candidates/${warehouseInventoryId}`)
  },
  createStocktake(data: StocktakeForm, idempotencyKey: string) {
    return request.post<BaseRecord, BaseRecord>('/api/inventory/counts', data, {
      headers: { 'Idempotency-Key': idempotencyKey }
    })
  },
  approveStocktake(id: ApiId, action: 'APPROVE' | 'REJECT', remark?: string) {
    return request.put<BaseRecord, BaseRecord>(`/api/inventory/counts/${id}/approve`, { action, remark })
  }
}

export const transferApi = {
  page(params: PageQuery) {
    return request.get<PageResult<BaseRecord>, PageResult<BaseRecord>>('/api/transfers', { params })
  },
  pendingReceipt(params: PageQuery) {
    return request.get<PageResult<BaseRecord>, PageResult<BaseRecord>>('/api/transfers/pending-receipt', { params })
  },
  detail(id: ApiId) {
    return request.get<BaseRecord, BaseRecord>(`/api/transfers/${id}`)
  },
  receiptCandidates(id: ApiId) {
    return request.get<BaseRecord, BaseRecord>(`/api/transfers/${id}/receipt-candidates`)
  },
  createOutbound(data: TransferOutboundForm, idempotencyKey: string) {
    return request.post<BaseRecord, BaseRecord>('/api/transfers/outbound', data, {
      headers: { 'Idempotency-Key': idempotencyKey }
    })
  },
  createReceipt(id: ApiId, remark?: string) {
    return request.post<BaseRecord, BaseRecord>(`/api/transfers/${id}/receipt`, { remark })
  }
}
