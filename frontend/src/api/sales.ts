import request from '@/api/request'
import type { BaseRecord } from '@/api/baseData'
import type { PageQuery, PageResult } from '@/types/api'

type ApiId = string | number

export interface SalesOrderItemForm {
  id?: ApiId
  skuId?: ApiId
  quantity?: number
  unitPrice?: number
  remark?: string
}

export interface SalesOrderForm {
  remark?: string
  items: SalesOrderItemForm[]
}

export interface SalesQuoteForm {
  action: 'ACCEPT' | 'REJECT'
  validUntil?: string
  paymentTerms?: string
  remark?: string
  items?: Array<{
    id?: ApiId
    skuCode?: string
    skuName?: string
    spec?: string
    unit?: string
    quantity?: number
    unitPrice?: number
  }>
}

export interface ContractForm {
  salesOrderId?: ApiId
  contractName?: string
  expiryDate?: string
  remark?: string
}

export interface OutboundNoteItemForm {
  id?: ApiId
  sourceItemId?: ApiId
  skuId?: ApiId
  batchId?: ApiId
  plannedQuantity?: number
  remark?: string
}

export interface OutboundNoteForm {
  sourceType?: string
  sourceId?: ApiId
  warehouseId?: ApiId
  outboundType?: string
  remark?: string
  items: OutboundNoteItemForm[]
}

export const salesOrderApi = {
  page(params: PageQuery) {
    return request.get<PageResult<BaseRecord>, PageResult<BaseRecord>>('/api/sales-orders', { params })
  },
  myQuotations(params: PageQuery) {
    return request.get<PageResult<BaseRecord>, PageResult<BaseRecord>>('/api/sales-orders/my-quotations', { params })
  },
  detail(id: ApiId) {
    return request.get<BaseRecord, BaseRecord>(`/api/sales-orders/${id}`)
  },
  create(data: SalesOrderForm, idempotencyKey: string) {
    return request.post<BaseRecord, BaseRecord>('/api/sales-orders', data, {
      headers: { 'Idempotency-Key': idempotencyKey }
    })
  },
  quote(id: ApiId, data: SalesQuoteForm) {
    return request.put<BaseRecord, BaseRecord>(`/api/sales-orders/${id}/quote`, data)
  },
  acceptQuote(id: ApiId, action: 'ACCEPT' | 'REJECT') {
    return request.put<BaseRecord, BaseRecord>(`/api/sales-orders/${id}/accept-quote`, { action })
  },
  sign(id: ApiId, remark?: string) {
    return request.put<BaseRecord, BaseRecord>(`/api/sales-orders/${id}/sign`, { remark })
  },
  cancel(id: ApiId, remark?: string) {
    return request.put<BaseRecord, BaseRecord>(`/api/sales-orders/${id}/cancel`, { remark })
  }
}

export const contractApi = {
  page(params: PageQuery) {
    return request.get<PageResult<BaseRecord>, PageResult<BaseRecord>>('/api/contracts', { params })
  },
  detail(id: ApiId) {
    return request.get<BaseRecord, BaseRecord>(`/api/contracts/${id}`)
  },
  create(data: ContractForm, idempotencyKey: string) {
    return request.post<BaseRecord, BaseRecord>('/api/contracts', data, {
      headers: { 'Idempotency-Key': idempotencyKey }
    })
  },
  send(id: ApiId) {
    return request.put<BaseRecord, BaseRecord>(`/api/contracts/${id}/send`)
  },
  sign(id: ApiId) {
    return request.put<BaseRecord, BaseRecord>(`/api/contracts/${id}/sign`)
  },
  reject(id: ApiId, remark?: string) {
    return request.put<BaseRecord, BaseRecord>(`/api/contracts/${id}/reject`, { remark })
  }
}

export const outboundNoteApi = {
  page(params: PageQuery) {
    return request.get<PageResult<BaseRecord>, PageResult<BaseRecord>>('/api/outbound-notes', { params })
  },
  detail(id: ApiId) {
    return request.get<BaseRecord, BaseRecord>(`/api/outbound-notes/${id}`)
  },
  create(data: OutboundNoteForm, idempotencyKey: string) {
    return request.post<BaseRecord, BaseRecord>('/api/outbound-notes', data, {
      headers: { 'Idempotency-Key': idempotencyKey }
    })
  },
  update(id: ApiId, data: Partial<OutboundNoteForm>) {
    return request.put<BaseRecord, BaseRecord>(`/api/outbound-notes/${id}`, data)
  },
  submit(id: ApiId) {
    return request.put<string, string>(`/api/outbound-notes/${id}/submit`)
  },
  cancel(id: ApiId) {
    return request.put<string, string>(`/api/outbound-notes/${id}/cancel`)
  },
  ship(id: ApiId) {
    return request.put<string, string>(`/api/outbound-notes/${id}/ship`)
  },
  remove(id: ApiId) {
    return request.delete<string, string>(`/api/outbound-notes/${id}`)
  }
}
