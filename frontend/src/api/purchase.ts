import request from '@/api/request'
import type { PageQuery, PageResult } from '@/types/api'
import type { BaseRecord } from '@/api/baseData'

type ApiId = string | number

export interface PurchaseOrderItemForm {
  id?: ApiId
  skuId?: ApiId
  quantity?: number
  unitPrice?: number
  remark?: string
}

export interface PurchaseOrderForm {
  supplierId?: ApiId
  deliveryDate?: string
  remark?: string
  items: PurchaseOrderItemForm[]
}

export interface ReceiptNoteItemForm {
  skuId?: ApiId
  quantity?: number
  unitPrice?: number
  productionDate?: string
  expiryDate?: string
  remark?: string
}

export interface ReceiptNoteForm {
  purchaseOrderId?: ApiId
  warehouseId?: ApiId
  supplierId?: ApiId
  receiptType?: string
  remark?: string
  items: ReceiptNoteItemForm[]
}

export interface InspectionItemForm {
  id?: ApiId
  passedQuantity?: number
  failedQuantity?: number
  inspectionRemark?: string
}

export interface SettlementForm {
  purchaseOrderId?: ApiId
  remark?: string
}

export const purchaseOrderApi = {
  page(params: PageQuery) {
    return request.get<PageResult<BaseRecord>, PageResult<BaseRecord>>('/api/purchase-orders', { params })
  },
  pendingReceipt(params: PageQuery) {
    return request.get<PageResult<BaseRecord>, PageResult<BaseRecord>>('/api/purchase-orders/pending-receipt', { params })
  },
  detail(id: ApiId) {
    return request.get<BaseRecord, BaseRecord>(`/api/purchase-orders/${id}`)
  },
  receiptCandidates(id: ApiId) {
    return request.get<BaseRecord, BaseRecord>(`/api/purchase-orders/${id}/receipt-candidates`)
  },
  create(data: PurchaseOrderForm, idempotencyKey: string) {
    return request.post<BaseRecord, BaseRecord>('/api/purchase-orders', data, {
      headers: { 'Idempotency-Key': idempotencyKey }
    })
  },
  update(id: ApiId, data: PurchaseOrderForm) {
    return request.put<BaseRecord, BaseRecord>(`/api/purchase-orders/${id}`, data)
  },
  cancel(id: ApiId, remark?: string) {
    return request.put<string, string>(`/api/purchase-orders/${id}/cancel`, { remark })
  },
  remove(id: ApiId) {
    return request.delete<string, string>(`/api/purchase-orders/${id}`)
  }
}

export const receiptNoteApi = {
  page(params: PageQuery) {
    return request.get<PageResult<BaseRecord>, PageResult<BaseRecord>>('/api/receipt-notes', { params })
  },
  detail(id: ApiId) {
    return request.get<BaseRecord, BaseRecord>(`/api/receipt-notes/${id}`)
  },
  create(data: ReceiptNoteForm, idempotencyKey: string) {
    return request.post<BaseRecord, BaseRecord>('/api/receipt-notes', data, {
      headers: { 'Idempotency-Key': idempotencyKey }
    })
  },
  inspect(id: ApiId, items: InspectionItemForm[]) {
    return request.put<BaseRecord, BaseRecord>(`/api/receipt-notes/${id}/inspection`, { items })
  },
  remove(id: ApiId) {
    return request.delete<string, string>(`/api/receipt-notes/${id}`)
  }
}

export const settlementApi = {
  page(params: PageQuery) {
    return request.get<PageResult<BaseRecord>, PageResult<BaseRecord>>('/api/purchase-settlements', { params })
  },
  detail(id: ApiId) {
    return request.get<BaseRecord, BaseRecord>(`/api/purchase-settlements/${id}`)
  },
  create(data: SettlementForm, idempotencyKey: string) {
    return request.post<BaseRecord, BaseRecord>('/api/purchase-settlements', data, {
      headers: { 'Idempotency-Key': idempotencyKey }
    })
  },
  confirm(id: ApiId, data: { totalPaidAmount?: number; remark?: string }, idempotencyKey: string) {
    return request.put<string, string>(`/api/purchase-settlements/${id}/confirm`, data, {
      headers: { 'Idempotency-Key': idempotencyKey }
    })
  },
  recordPayment(id: ApiId, data: { paymentAmount?: number; paymentMethod?: string; remark?: string }, idempotencyKey: string) {
    return request.post<string, string>(`/api/purchase-settlements/${id}/payments`, data, {
      headers: { 'Idempotency-Key': idempotencyKey }
    })
  },
  remove(id: ApiId) {
    return request.delete<string, string>(`/api/purchase-settlements/${id}`)
  }
}
