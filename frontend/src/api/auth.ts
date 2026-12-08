import request from '@/api/request'
import type { LoginResponse, MerchantSearchItem, UserInfo } from '@/types/api'

export interface LoginParams {
  username: string
  password: string
}

export interface RegisterParams {
  username: string
  password: string
  realName: string
  phone: string
  merchantId: number
}

export interface ChangePasswordParams {
  oldPassword: string
  newPassword: string
}

export const authApi = {
  login(data: LoginParams) {
    return request.post<LoginResponse, LoginResponse>('/api/auth/login', data)
  },
  register(data: RegisterParams, idempotencyKey: string) {
    return request.post<string, string>('/api/auth/register', data, {
      headers: { 'Idempotency-Key': idempotencyKey }
    })
  },
  logout() {
    return request.post<void, void>('/api/auth/logout')
  },
  me() {
    return request.get<UserInfo, UserInfo>('/api/auth/me')
  },
  changePassword(data: ChangePasswordParams) {
    return request.put<string, string>('/api/users/me/password', data)
  },
  searchMerchants(keyword: string) {
    return request.get<MerchantSearchItem[], MerchantSearchItem[]>('/api/merchants/search', {
      params: { keyword }
    })
  }
}
