import axios, { AxiosError } from 'axios'
import { ElMessage } from 'element-plus'
import router from '@/router'
import { useUserStore } from '@/stores/user'
import type { Result } from '@/types/api'

const request = axios.create({
  baseURL: '',
  timeout: 15000
})

request.interceptors.request.use((config) => {
  const userStore = useUserStore()

  if (userStore.token) {
    config.headers.Authorization = `Bearer ${userStore.token}`
  }

  return config
})

request.interceptors.response.use(
  (response) => {
    const result = response.data as Result<unknown>

    if (!result || typeof result.code !== 'number') {
      return response.data
    }

    if (result.code === 200) {
      return result.data
    }

    if (result.code === 401) {
      const userStore = useUserStore()
      userStore.logout()
      ElMessage.error(result.message || '登录已失效，请重新登录')
      router.replace('/login')
      return Promise.reject(new Error(result.message || '未登录'))
    }

    if (result.code === 403) {
      ElMessage.error(result.message || '无权限访问')
      return Promise.reject(new Error(result.message || '无权限访问'))
    }

    ElMessage.error(result.message || '请求失败')
    return Promise.reject(new Error(result.message || '请求失败'))
  },
  (error: AxiosError) => {
    const message = error.response ? `请求失败：${error.response.status}` : '无法连接后端服务'
    ElMessage.error(message)
    return Promise.reject(error)
  }
)

export default request

