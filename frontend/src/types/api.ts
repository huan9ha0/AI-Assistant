export interface Result<T> {
  code: number
  message: string
  data: T
}

export interface PageResult<T> {
  records: T[]
  size: number | string
  current: number | string
  hasMore: boolean
}

export interface CursorPageResult<T> {
  records: T[]
  hasMore: boolean
  nextCreateTime?: string | null
  nextId?: string | null
}

export interface CursorPageQuery {
  pageSize?: number
  lastCreateTime?: string
  lastId?: string
  [key: string]: string | number | undefined
}

export interface UserInfo {
  id: string | number
  username: string
  realName: string
  roleId: string | number
  roleName: string
  phone?: string
  merchantId?: string | number
  merchantName?: string
  avatarUrl?: string
}

export interface LoginResponse {
  token: string
  user: UserInfo
}

export interface MerchantSearchItem {
  id: string | number
  merchantName: string
  contactPerson?: string
  contactPhone?: string
}

export interface PageQuery {
  page?: number
  pageSize?: number
  keyword?: string
  [key: string]: string | number | undefined
}
