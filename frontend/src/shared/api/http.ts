import { useAuthStore } from '../store/authStore'

const ERROR_CODE_MESSAGES: Record<string, string> = {
  UNAUTHORIZED: '请先登录或切换演示身份',
  FORBIDDEN: '当前身份无权执行此操作',
  ORDER_FORBIDDEN: '无权访问他人订单',
  INSUFFICIENT_STOCK: '库存不足，请调整数量后重试',
  CART_MISMATCH: '购物车已更新，请刷新后重新结算',
  IDEMPOTENCY_CONFLICT: '重复提交了不同内容的订单请求，请刷新重试',
  COUPON_NOT_APPLICABLE: '所选优惠券不满足使用条件',
  COUPON_UNAVAILABLE: '优惠券不可用或已锁定',
  RATE_LIMITED: '请求过于频繁，请稍后再试',
  PAYMENT_CHANNEL_UNAVAILABLE: '当前环境未启用可用支付渠道',
  BILL_READER_UNAVAILABLE: '当前渠道未配置自动账单读取器',
}

export class ApiError extends Error {
  status: number
  code?: string
  rawMessage: string

  constructor(status: number, rawMessage: string, code?: string) {
    const friendly = (code && ERROR_CODE_MESSAGES[code]) || rawMessage || `请求失败 (${status})`
    super(friendly)
    this.name = 'ApiError'
    this.status = status
    this.code = code
    this.rawMessage = rawMessage
  }
}

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'
  body?: unknown
  headers?: Record<string, string>
  skipAuth?: boolean
}

export async function apiRequest<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const { method = 'GET', body, headers = {}, skipAuth = false } = options
  const token = useAuthStore.getState().session?.token

  const finalHeaders: Record<string, string> = {
    Accept: 'application/json',
    ...headers,
  }
  if (body !== undefined) {
    finalHeaders['Content-Type'] = 'application/json'
  }
  if (!skipAuth && token) {
    finalHeaders['Authorization'] = `Bearer ${token}`
  }

  const response = await fetch(path, {
    method,
    headers: finalHeaders,
    body: body === undefined ? undefined : JSON.stringify(body),
  })

  if (response.status === 204) {
    return undefined as T
  }

  const contentType = response.headers.get('content-type') || ''
  const text = await response.text()
  const parsed = contentType.includes('application/json') && text ? safeJsonParse(text) : null

  if (!response.ok) {
    const code = parsed?.code ?? parsed?.error
    const message = parsed?.message ?? (text || response.statusText)
    throw new ApiError(response.status, String(message), code ? String(code) : undefined)
  }

  return (parsed ?? text) as T
}

function safeJsonParse(text: string): Record<string, unknown> | null {
  try {
    return JSON.parse(text) as Record<string, unknown>
  } catch {
    return null
  }
}
