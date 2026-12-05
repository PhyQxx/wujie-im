import axios, { CanceledError, type AxiosRequestConfig, type InternalAxiosRequestConfig, type AxiosResponse } from 'axios'
import { ElMessage } from 'element-plus'
import { encrypt, decrypt } from './crypto'

declare module 'axios' {
  interface AxiosRequestConfig {
    silent?: boolean
    accountId?: string
    includeHeaders?: boolean
  }
}

// 需要加解密的接口路径前缀
const CRYPTO_PATHS = ['/message', '/conversation', '/friend', '/group', '/robot']

// 判断是否需要加解密
function needsCrypto(url: string): boolean {
  return CRYPTO_PATHS.some(path => url.startsWith(path))
}

// 创建 axios 实例
const request = axios.create({
  baseURL: '/api',
  timeout: 10000
})

let refreshPromise: Promise<string> | null = null
function refreshAccessToken(): Promise<string> {
  if (!refreshPromise) {
    const refreshToken = localStorage.getItem('refreshToken')
    refreshPromise = axios.post('/api/auth/refresh', { refreshToken }, { timeout: 10000 }).then(response => {
      const result = response.data
      if (result.code !== 200 || !result.data?.accessToken || localStorage.getItem('refreshToken') !== refreshToken) {
        throw new Error('登录已失效')
      }
      localStorage.setItem('accessToken', result.data.accessToken)
      if (result.data.refreshToken) localStorage.setItem('refreshToken', result.data.refreshToken)
      return result.data.accessToken
    }).finally(() => { refreshPromise = null })
  }
  return refreshPromise
}

// 请求拦截器：添加 JWT + 请求加密
request.interceptors.request.use((config: InternalAxiosRequestConfig) => {
  if (config.accountId && config.accountId !== localStorage.getItem('userId')) throw new CanceledError()
  const token = localStorage.getItem('accessToken')
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }

  // 对 /message 和 /conversation 的 POST/PUT 请求加密 data 字段
  if (!(config as any)._encrypted && config.data && needsCrypto(config.url || '') && ['POST', 'PUT'].includes(config.method?.toUpperCase() || '')) {
    const encryptedData = encrypt(JSON.stringify(config.data))
    config.data = { data: encryptedData }
    ;(config as any)._encrypted = true
  }

  return config
})

// 响应拦截器：处理响应加密
request.interceptors.response.use(
  async (response: AxiosResponse) => {
    if (response.config.responseType === 'blob' && response.data instanceof Blob) {
      if (response.data.type !== 'application/json') return response.data
      response.data = JSON.parse(await response.data.text())
    }
    const res = response.data
    const url = response.config.url || ''

    // 对 /message 和 /conversation 的响应 data 字段解密
    if (needsCrypto(url) && res?.data && typeof res.data === 'string') {
      try {
        res.data = JSON.parse(decrypt(res.data))
      } catch (e: any) {
        console.warn('[crypto] 解密响应 data 失败:', e.message)
      }
    }

    if (res.code !== 200) {
      if (!response.config.silent) ElMessage.error(res.msg || '请求失败')
      return Promise.reject(res)
    }
    return response.config.includeHeaders ? { result: res, headers: response.headers } : res
  },
  async (error) => {
    const config = error.config
    if (error.code === 'ERR_CANCELED' || (config?.accountId && config.accountId !== localStorage.getItem('userId'))) {
      return Promise.reject(error)
    }
    if (error.response?.status === 401 && config && !config._retried && !config.url?.startsWith('/auth/') && localStorage.getItem('refreshToken')) {
      config._retried = true
      try {
        await refreshAccessToken()
      } catch {
        if (config.accountId && config.accountId !== localStorage.getItem('userId')) return Promise.reject(error)
        localStorage.removeItem('accessToken')
        localStorage.removeItem('refreshToken')
        window.location.href = '/login'
        return Promise.reject(error)
      }
      return request(config)
    }
    if (error.response?.status === 401) {
      ElMessage.error('登录已过期，请重新登录')
      localStorage.removeItem('accessToken')
      localStorage.removeItem('refreshToken')
      window.location.href = '/login'
    } else if (!config?.silent) {
      ElMessage.error(error.message || '网络错误')
    }
    return Promise.reject(error)
  }
)

// 封装的请求方法
const api = {
  get: <T = any>(url: string, config?: AxiosRequestConfig) =>
    request.get<T>(url, config),

  getWithHeaders: <T>(url: string, config?: AxiosRequestConfig) =>
    request.get<T, { result: { code: number; msg: string; data: T }; headers: AxiosResponse['headers'] }>(
      url, { ...config, includeHeaders: true }),

  post: <T = any>(url: string, data?: any, config?: AxiosRequestConfig) =>
    request.post<T>(url, data, config),

  put: <T = any>(url: string, data?: any, config?: AxiosRequestConfig) =>
    request.put<T>(url, data, config),

  patch: <T = any>(url: string, data?: any, config?: AxiosRequestConfig) =>
    request.patch<T>(url, data, config),

  delete: <T = any>(url: string, config?: AxiosRequestConfig) =>
    request.delete<T>(url, config)
}

export default api
