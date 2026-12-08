import request from '@/api/request'
import type { PageQuery, PageResult } from '@/types/api'

export interface BusinessPageConfig {
  title: string
  description: string
  listUrl?: string
  detailUrl?: string
  createUrl?: string
  updateUrl?: string
  deleteUrl?: string
  actions?: string[]
}

export interface GenericRecord {
  id?: string | number
  [key: string]: unknown
}

export const businessApi = {
  page<T = GenericRecord>(url: string, params: PageQuery) {
    return request.get<PageResult<T>, PageResult<T>>(url, { params })
  },
  detail<T = GenericRecord>(url: string) {
    return request.get<T, T>(url)
  }
}
