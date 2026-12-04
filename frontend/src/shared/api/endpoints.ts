import { apiRequest } from './http'
import type {
  AddressItem,
  AftersaleResponse,
  AftersaleType,
  AuditPageResponse,
  AuthMeResponse,
  AuthTokenResponse,
  CartResponse,
  CouponCampaign,
  DeadLetterItem,
  DemoPaymentActionResponse,
  InventorySnapshot,
  OrderDetail,
  PaymentResponse,
  PointsAccount,
  PointsLedgerItem,
  ProductDetail,
  ProductReviewItem,
  ProductReviewPage,
  ReconciliationBatch,
  ReconciliationDiscrepancy,
  ShipmentResponse,
  UserCoupon,
  UserRole,
} from './types'

export const authApi = {
  register: (username: string, password: string, nickname?: string) =>
    apiRequest<AuthTokenResponse>('/api/v1/auth/register', {
      method: 'POST',
      body: { username, password, nickname: nickname?.trim() || undefined },
      skipAuth: true,
    }),
  login: (username: string, password: string) =>
    apiRequest<AuthTokenResponse>('/api/v1/auth/login', {
      method: 'POST',
      body: { username, password },
      skipAuth: true,
    }),
  logout: () =>
    apiRequest<{ loggedOut: boolean }>('/api/v1/auth/logout', {
      method: 'POST',
    }),
  me: () => apiRequest<AuthMeResponse>('/api/v1/auth/me'),
  devLogin: (username: string, role: UserRole) =>
    apiRequest<AuthTokenResponse>('/api/v1/dev/auth/token', {
      method: 'POST',
      body: { username, role },
      skipAuth: true,
    }),
}

export const catalogApi = {
  listOnSale: (page = 0, size = 20) =>
    apiRequest<ProductDetail[]>(`/api/v1/products?page=${page}&size=${size}`, { skipAuth: true }),
  getDetail: (productId: number) =>
    apiRequest<ProductDetail>(`/api/v1/products/${productId}`, { skipAuth: true }),
  listReviews: (productId: number, offset = 0, limit = 20) =>
    apiRequest<ProductReviewPage>(
      `/api/v1/products/${productId}/reviews?offset=${offset}&limit=${limit}`,
      { skipAuth: true },
    ),
  listAdminProducts: (status?: string, page = 0, size = 50) => {
    const qs = new URLSearchParams({ page: String(page), size: String(size) })
    if (status) qs.set('status', status)
    return apiRequest<ProductDetail[]>(`/api/v1/admin/products?${qs.toString()}`)
  },
  createProduct: (payload: {
    name: string
    description: string
    skus: Array<{ skuCode: string; skuName: string; priceFen: number }>
  }) => apiRequest<ProductDetail>('/api/v1/admin/products', { method: 'POST', body: payload }),
  publishProduct: (productId: number) =>
    apiRequest<ProductDetail>(`/api/v1/admin/products/${productId}/publish`, { method: 'POST' }),
  unpublishProduct: (productId: number) =>
    apiRequest<ProductDetail>(`/api/v1/admin/products/${productId}/unpublish`, { method: 'POST' }),
}

export const inventoryApi = {
  getBatch: (skuIds: number[]) => {
    if (skuIds.length === 0) return Promise.resolve<InventorySnapshot[]>([])
    const qs = skuIds.map((id) => `skuIds=${id}`).join('&')
    return apiRequest<InventorySnapshot[]>(`/api/v1/inventory?${qs}`, { skipAuth: true })
  },
  initDevInventory: (skuId: number, availableQty: number) =>
    apiRequest<InventorySnapshot>(`/api/v1/dev/inventory/${skuId}/init`, {
      method: 'POST',
      body: { availableQty },
    }),
}

export const cartApi = {
  getCart: () => apiRequest<CartResponse>('/api/v1/cart'),
  addItem: (skuId: number, quantity: number) =>
    apiRequest<CartResponse>('/api/v1/cart/items', { method: 'POST', body: { skuId, quantity } }),
  updateItem: (skuId: number, quantity: number, selected?: boolean) =>
    apiRequest<CartResponse>(`/api/v1/cart/items/${skuId}`, {
      method: 'PUT',
      body: selected === undefined ? { quantity } : { quantity, selected },
    }),
  removeItem: (skuId: number) =>
    apiRequest<CartResponse>(`/api/v1/cart/items/${skuId}`, { method: 'DELETE' }),
  clear: () => apiRequest<void>('/api/v1/cart', { method: 'DELETE' }),
}

export const addressApi = {
  list: () => apiRequest<AddressItem[]>('/api/v1/addresses'),
  create: (payload: {
    receiverName: string
    receiverPhone: string
    province: string
    city: string
    district: string
    detail: string
    isDefault?: boolean
  }) => apiRequest<AddressItem>('/api/v1/addresses', { method: 'POST', body: payload }),
  update: (
    addressId: number,
    payload: {
      receiverName: string
      receiverPhone: string
      province: string
      city: string
      district: string
      detail: string
      isDefault?: boolean
    },
  ) => apiRequest<AddressItem>(`/api/v1/addresses/${addressId}`, { method: 'PUT', body: payload }),
  setDefault: (addressId: number) =>
    apiRequest<AddressItem>(`/api/v1/addresses/${addressId}/default`, { method: 'POST' }),
  remove: (addressId: number) =>
    apiRequest<void>(`/api/v1/addresses/${addressId}`, { method: 'DELETE' }),
}

export const couponApi = {
  listCampaigns: () => apiRequest<CouponCampaign[]>('/api/v1/coupons/campaigns'),
  claim: (campaignId: number) =>
    apiRequest<UserCoupon>(`/api/v1/coupons/campaigns/${campaignId}/claim`, { method: 'POST' }),
  listMy: () => apiRequest<UserCoupon[]>('/api/v1/coupons/my'),
  createCampaign: (payload: {
    name: string
    minSpendFen: number
    discountFen: number
    totalCount: number
    claimStartAt: string
    claimEndAt: string
    validFrom: string
    validUntil: string
  }) => apiRequest<CouponCampaign>('/api/v1/admin/coupons/campaigns', { method: 'POST', body: payload }),
}

export const orderApi = {
  listMyOrders: (status?: string, offset = 0, limit = 20) => {
    const qs = new URLSearchParams({ offset: String(offset), limit: String(limit) })
    if (status) qs.set('status', status)
    return apiRequest<OrderDetail[]>(`/api/v1/orders?${qs.toString()}`)
  },
  listAdminOrders: (status?: string, offset = 0, limit = 50) => {
    const qs = new URLSearchParams({ offset: String(offset), limit: String(limit) })
    if (status) qs.set('status', status)
    return apiRequest<OrderDetail[]>(`/api/v1/admin/orders?${qs.toString()}`)
  },
  create: (
    idempotencyKey: string,
    payload: {
      items: Array<{ skuId: number; quantity: number; cartVersion: number }>
      couponId?: number | null
      addressId?: number | null
    },
  ) =>
    apiRequest<OrderDetail>('/api/v1/orders', {
      method: 'POST',
      headers: { 'Idempotency-Key': idempotencyKey },
      body: payload,
    }),
  getDetail: (orderNo: string) => apiRequest<OrderDetail>(`/api/v1/orders/${orderNo}`),
  getShipment: (orderNo: string) => apiRequest<ShipmentResponse>(`/api/v1/orders/${orderNo}/shipment`),
  confirmReceipt: (orderNo: string) =>
    apiRequest<ShipmentResponse>(`/api/v1/orders/${orderNo}/confirm-receipt`, { method: 'POST' }),
  shipOrder: (orderNo: string, carrier: string, trackingNo: string) =>
    apiRequest<ShipmentResponse>(`/api/v1/admin/orders/${orderNo}/ship`, {
      method: 'POST',
      body: { carrier, trackingNo },
    }),
  submitReview: (orderNo: string, orderItemId: number, rating: number, content: string) =>
    apiRequest<ProductReviewItem>(`/api/v1/orders/${orderNo}/items/${orderItemId}/reviews`, {
      method: 'POST',
      body: { rating, content },
    }),
}

export const paymentApi = {
  initiate: (orderNo: string) =>
    apiRequest<PaymentResponse>(`/api/v1/orders/${orderNo}/payments`, { method: 'POST' }),
  query: (orderNo: string) => apiRequest<PaymentResponse>(`/api/v1/orders/${orderNo}/payment`),
  demoConfirm: (paymentNo: string, sendCallback = true) =>
    apiRequest<DemoPaymentActionResponse>(
      `/api/v1/dev/payments/${paymentNo}/confirm?sendCallback=${sendCallback}`,
      { method: 'POST' },
    ),
  demoFail: (paymentNo: string, sendCallback = true) =>
    apiRequest<DemoPaymentActionResponse>(
      `/api/v1/dev/payments/${paymentNo}/fail?sendCallback=${sendCallback}`,
      { method: 'POST' },
    ),
  demoChannelRefund: (aftersaleNo: string) =>
    apiRequest<Record<string, unknown>>(`/api/v1/dev/payments/refunds/${aftersaleNo}`, { method: 'POST' }),
}

export const aftersaleApi = {
  apply: (payload: { orderNo: string; type: AftersaleType; reason: string }) =>
    apiRequest<AftersaleResponse>('/api/v1/aftersales', { method: 'POST', body: payload }),
  listMy: () => apiRequest<AftersaleResponse[]>('/api/v1/aftersales'),
  getDetail: (aftersaleNo: string) => apiRequest<AftersaleResponse>(`/api/v1/aftersales/${aftersaleNo}`),
  submitReturnShipment: (aftersaleNo: string, carrier: string, trackingNo: string) =>
    apiRequest<AftersaleResponse>(`/api/v1/aftersales/${aftersaleNo}/return-shipment`, {
      method: 'POST',
      body: { carrier, trackingNo },
    }),
  listAdmin: (status?: string) => {
    const qs = status ? `?status=${encodeURIComponent(status)}` : ''
    return apiRequest<AftersaleResponse[]>(`/api/v1/admin/aftersales${qs}`)
  },
  approve: (aftersaleNo: string, note: string) =>
    apiRequest<AftersaleResponse>(`/api/v1/admin/aftersales/${aftersaleNo}/approve`, {
      method: 'POST',
      body: { note },
    }),
  reject: (aftersaleNo: string, note: string) =>
    apiRequest<AftersaleResponse>(`/api/v1/admin/aftersales/${aftersaleNo}/reject`, {
      method: 'POST',
      body: { note },
    }),
  acceptReturn: (aftersaleNo: string, note: string) =>
    apiRequest<AftersaleResponse>(`/api/v1/admin/aftersales/${aftersaleNo}/return-acceptance`, {
      method: 'POST',
      body: { note },
    }),
}

export const pointsApi = {
  getAccount: () => apiRequest<PointsAccount>('/api/v1/points/account'),
  getLedger: () => apiRequest<PointsLedgerItem[]>('/api/v1/points/ledger'),
}

export const reconciliationApi = {
  fetchBill: (billDate: string, channel = 'TEST_PAY', merchantId = 'MCH_TEST_001', currency = 'CNY') =>
    apiRequest<ReconciliationBatch>('/api/v1/admin/reconciliation/batches/fetch', {
      method: 'POST',
      body: { channel, merchantId, billDate, currency },
    }),
  listBatches: () => apiRequest<ReconciliationBatch[]>('/api/v1/admin/reconciliation/batches'),
  listDiscrepancies: (batchNo?: string) => {
    const qs = batchNo ? `?batchNo=${encodeURIComponent(batchNo)}` : ''
    return apiRequest<ReconciliationDiscrepancy[]>(`/api/v1/admin/reconciliation/discrepancies${qs}`)
  },
  resolveDiscrepancy: (discrepancyNo: string, action: string, note: string) =>
    apiRequest<ReconciliationDiscrepancy>(
      `/api/v1/admin/reconciliation/discrepancies/${discrepancyNo}/resolve`,
      { method: 'POST', body: { action, note } },
    ),
}

export const opsAdminApi = {
  listDeadLetters: (status?: string) => {
    const qs = status ? `?status=${encodeURIComponent(status)}` : ''
    return apiRequest<DeadLetterItem[]>(`/api/v1/admin/dead-letters${qs}`)
  },
  replayDeadLetter: (id: number) =>
    apiRequest<Record<string, unknown>>(`/api/v1/admin/dead-letters/${id}/replay`, { method: 'POST' }),
  replayBatch: () =>
    apiRequest<Record<string, unknown>>('/api/v1/admin/dead-letters/replay-batch', {
      method: 'POST',
      body: { limit: 20 },
    }),
  listAuditLogs: (limit = 50) =>
    apiRequest<AuditPageResponse>(`/api/v1/admin/audit-logs?limit=${limit}`),
}
