import request from '@/api/request'
import type { PageQuery, PageResult } from '@/types/api'

export interface BaseRecord {
  id?: string | number
  [key: string]: unknown
}

export interface MerchantForm {
  merchantName: string
  contactPerson?: string
  contactPhone?: string
  contactAddress?: string
  cooperationLevel?: number
  receivableBalance?: number
  remark?: string
}

export interface SupplierForm {
  supplierName: string
  contactPerson?: string
  contactPhone?: string
  contactAddress?: string
  cooperationLevel?: number
  bankName?: string
  bankAccount?: string
  remark?: string
}

export interface ProductForm {
  productName: string
  unit: string
  description?: string
}

export interface SkuForm {
  productId?: string | number
  skuName: string
  spec?: string
  purchasePrice?: number
  salesPrice?: number
  imageUrl?: string
}

export interface WarehouseForm {
  warehouseName: string
  warehouseCode: string
  address?: string
  contactPerson?: string
  contactPhone?: string
  isEnabled?: number
}

export interface UserForm {
  username?: string
  password?: string
  realName?: string
  phone?: string
  roleId?: string | number
  merchantName?: string
  newPassword?: string
  avatarUrl?: string
  isEnabled?: number
}

function page<T = BaseRecord>(url: string, params: PageQuery) {
  return request.get<PageResult<T>, PageResult<T>>(url, { params })
}

type ApiId = string | number

function detail<T = BaseRecord>(url: string, id: ApiId) {
  return request.get<T, T>(`${url}/${id}`)
}

function create<T, R = T>(url: string, data: T) {
  return request.post<R, R>(url, data)
}

function update<T, R = T>(url: string, id: ApiId, data: T) {
  return request.put<R, R>(`${url}/${id}`, data)
}

function remove(url: string, id: ApiId) {
  return request.delete<string, string>(`${url}/${id}`)
}

export const merchantApi = {
  page(params: PageQuery & { cooperationLevel?: number; contactAddress?: string }) {
    return page('/api/merchants', params)
  },
  detail(id: ApiId) {
    return detail('/api/merchants', id)
  },
  create(data: MerchantForm) {
    return create<MerchantForm, string>('/api/merchants', data)
  },
  update(id: ApiId, data: Partial<MerchantForm>) {
    return update<Partial<MerchantForm>>('/api/merchants', id, data)
  }
}

export const supplierApi = {
  page(params: PageQuery & { cooperationLevel?: number }) {
    return page('/api/suppliers', params)
  },
  detail(id: ApiId) {
    return detail('/api/suppliers', id)
  },
  create(data: SupplierForm) {
    return create<SupplierForm>('/api/suppliers', data)
  },
  update(id: ApiId, data: Partial<SupplierForm>) {
    return update<Partial<SupplierForm>>('/api/suppliers', id, data)
  },
  remove(id: ApiId) {
    return remove('/api/suppliers', id)
  }
}

export const productApi = {
  page(params: PageQuery) {
    return page('/api/products', params)
  },
  detail(id: ApiId) {
    return detail('/api/products', id)
  },
  create(data: ProductForm) {
    return create<ProductForm>('/api/products', data)
  },
  update(id: ApiId, data: Partial<ProductForm>) {
    return update<Partial<ProductForm>, string>('/api/products', id, data)
  },
  toggleStatus(id: ApiId, enabled: boolean) {
    return request.put<{ enabled: boolean }, string>(`/api/products/${id}/status`, { enabled })
  }
}

export const skuApi = {
  page(params: PageQuery & { productId?: number }) {
    return page('/api/skus', params)
  },
  detail(id: ApiId) {
    return detail('/api/skus', id)
  },
  create(data: SkuForm) {
    return create<SkuForm>('/api/skus', data)
  },
  update(id: ApiId, data: Partial<SkuForm>) {
    return update<Partial<SkuForm>, string>('/api/skus', id, data)
  },
  toggleStatus(id: ApiId, enabled: boolean) {
    return request.put<{ enabled: boolean }, string>(`/api/skus/${id}/status`, { enabled })
  }
}

export const warehouseApi = {
  page(params: PageQuery & { isEnabled?: number }) {
    return page('/api/warehouses', params)
  },
  detail(id: ApiId) {
    return detail('/api/warehouses', id)
  },
  create(data: WarehouseForm) {
    return create<WarehouseForm, { message: string }>('/api/warehouses', data)
  },
  update(id: ApiId, data: Partial<WarehouseForm>) {
    return update<Partial<WarehouseForm>>('/api/warehouses', id, data)
  },
  remove(id: ApiId) {
    return remove('/api/warehouses', id)
  }
}

export const roleApi = {
  list() {
    return request.get<BaseRecord[], BaseRecord[]>('/api/roles')
  }
}

export const userApi = {
  page(params: PageQuery & { roleId?: string | number; isEnabled?: number }) {
    return page('/api/users', params)
  },
  detail(id: ApiId) {
    return detail('/api/users', id)
  },
  create(data: UserForm) {
    return create<UserForm, string>('/api/users', data)
  },
  update(id: ApiId, data: UserForm) {
    return update<UserForm, string>('/api/users', id, data)
  },
  toggleStatus(id: ApiId, isEnabled: number) {
    return request.put<{ isEnabled: number }, BaseRecord>(`/api/users/${id}/toggle-status`, { isEnabled })
  }
}
