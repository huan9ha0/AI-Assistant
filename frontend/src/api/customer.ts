import request from '@/api/request'
import type { PageQuery, PageResult } from '@/types/api'

type ApiId = string | number

export interface CustomerSku {
  id: ApiId
  productId?: ApiId
  productName?: string
  unit?: string
  skuCode?: string
  skuName?: string
  spec?: string
  salesPrice?: number
  imageUrl?: string
  createTime?: string
  updateTime?: string
}

export const customerSkuApi = {
  page(params: PageQuery) {
    return request.get<PageResult<CustomerSku>, PageResult<CustomerSku>>('/api/customer/skus', { params })
  },
  detail(id: ApiId) {
    return request.get<CustomerSku, CustomerSku>(`/api/customer/skus/${id}`)
  }
}
