export type UserRole = 'BUYER' | 'ADMIN'

export interface AuthTokenResponse {
  token: string
  user: AuthMeResponse
}

export interface AuthMeResponse {
  userId: number
  username: string
  nickname?: string
  role: UserRole
}

export interface SkuItem {
  skuId: number
  skuCode: string
  skuName: string
  priceFen: number
  status: 'ACTIVE' | 'INACTIVE'
}

export interface ProductDetail {
  productId: number
  name: string
  description: string
  status: 'DRAFT' | 'ON_SALE' | 'OFF_SALE'
  skus: SkuItem[]
}

export interface InventorySnapshot {
  skuId: number
  availableQty: number
  reservedQty: number
  soldQty: number
}

export interface CartItem {
  skuId: number
  quantity: number
  version: number
  selected: boolean
  productName: string
  skuName: string
  displayPriceFen: number | null
  sellable: boolean
}

export interface CartResponse {
  userId: number
  items: CartItem[]
}

export interface AddressItem {
  addressId: number
  receiverName: string
  receiverPhone: string
  province: string
  city: string
  district: string
  detail: string
  isDefault: boolean
  createdAt?: string
  updatedAt?: string
}

export interface CouponCampaign {
  campaignId: number
  name: string
  minSpendFen: number
  discountFen: number
  totalCount: number
  remainingCount: number
  claimStartAt: string
  claimEndAt: string
  validFrom: string
  validUntil: string
  status: string
}

export interface UserCoupon {
  couponId: number
  campaignId: number
  userId: number
  status: string
  minSpendFen: number
  discountFen: number
  validFrom: string
  validUntil: string
  lockedOrderNo?: string | null
  claimedAt?: string
  lockedAt?: string | null
  usedAt?: string | null
}

export interface OrderItem {
  orderItemId: number
  skuId: number
  productName: string
  skuName: string
  unitPrice: number
  quantity: number
  lineAmount: number
  cartVersion: number
}

export interface OrderAddress {
  addressId: number | null
  receiverName: string
  receiverPhone: string
  receiverAddress: string
}

export type OrderStatus = 'PENDING_PAYMENT' | 'PAID' | 'SHIPPED' | 'COMPLETED' | 'CLOSED'
export type RefundStatus = 'NONE' | 'REFUND_PENDING' | 'REFUNDED'

export interface OrderDetail {
  orderNo: string
  userId: number
  status: OrderStatus
  refundStatus: RefundStatus
  activeAftersaleNo: string | null
  refundedAmount: number
  refundedAt: string | null
  currency: string
  totalAmount: number
  couponId: number | null
  discountAmount: number
  payAmount: number
  expireAt: string | null
  paidAt: string | null
  shippedAt: string | null
  completedAt: string | null
  closedAt: string | null
  closeReason: string | null
  address: OrderAddress | null
  createdAt: string
  items: OrderItem[]
}

export interface PaymentResponse {
  paymentNo: string
  orderNo: string
  orderStatus: OrderStatus
  paymentStatus: 'PENDING' | 'VERIFYING' | 'SUCCEEDED' | 'CLOSED' | 'FAILED'
  channel: string
  merchantId: string
  productCode: string
  channelTradeNo: string | null
  payUrl: string | null
  currency: string
  amount: number
  paidAt: string | null
  nextVerifyAt: string | null
  failureReason: string | null
}

export interface DemoPaymentActionResponse {
  paymentNo: string
  orderNo: string
  channel: string
  channelTradeNo: string | null
  channelOutcome: string
  callbackSent: boolean
  callbackEventId: string | null
  paymentStatus: string | null
  orderStatus: string | null
}

export interface ShipmentResponse {
  orderNo: string
  carrier: string
  trackingNo: string
  orderStatus: OrderStatus
  shippedAt: string | null
  receivedAt: string | null
}

export interface ReturnShipmentView {
  carrier: string
  trackingNo: string
  submittedAt: string
}

export type AftersaleType = 'REFUND_ONLY' | 'RETURN_AND_REFUND'

export interface AftersaleResponse {
  aftersaleNo: string
  orderNo: string
  type: AftersaleType
  status: 'REQUESTED' | 'RETURN_PENDING' | 'REFUND_PENDING' | 'REFUNDED' | 'REJECTED'
  reason: string
  refundAmount: number
  currency: string
  refundNo: string | null
  refundFailureReason: string | null
  reviewNote: string | null
  reviewedAt: string | null
  refundedAt: string | null
  createdAt: string
  updatedAt: string
  returnShipment: ReturnShipmentView | null
  acceptedAt: string | null
}

export interface ProductReviewItem {
  reviewId: number
  skuId: number
  skuName: string
  rating: number
  content: string
  createdAt: string
}

export interface ProductReviewPage {
  items: ProductReviewItem[]
  offset: number
  limit: number
}

export interface PointsAccount {
  userId: number
  balance: number
  totalEarned: number
  totalDeducted: number
  updatedAt: string | null
}

export interface PointsLedgerItem {
  id: number
  userId: number
  orderNo: string
  eventId: string
  changeType: string
  pointsDelta: number
  balanceAfter: number
  remark: string | null
  createdAt: string
}

export interface ReconciliationBatch {
  batchNo: string
  channel: string
  merchantId: string
  billDate: string
  currency: string
  status: string
  windowGraceMinutes: number
  totalBillRecords: number
  totalLocalRecords: number
  matchedCount: number
  discrepancyCount: number
  runCount: number
  startedAt: string
  completedAt: string | null
}

export interface ReconciliationDiscrepancy {
  discrepancyNo: string
  channel: string
  merchantId: string
  billDate: string
  currency: string
  bizType: 'PAYMENT' | 'REFUND'
  discrepancyType: string
  localBizNo: string | null
  orderNo: string | null
  channelTradeNo: string | null
  localAmount: number | null
  channelAmount: number | null
  localStatus: string | null
  channelStatus: string | null
  status: 'OPEN' | 'RESOLVED' | 'IGNORED'
}

export interface DeadLetterItem {
  id: number
  eventId: string
  eventType: string
  consumerGroup: string
  topic: string
  aggregateId: string
  failureCount: number
  lastError: string | null
  status: string
  replayCount: number
  replayedAt: string | null
  createdAt: string
}

export interface AuditLogItem {
  id: number
  requestId: string
  actorUserId: number | null
  actorUsername: string | null
  actorRole: string | null
  httpMethod: string
  requestPath: string
  targetRef: string | null
  outcome: string
  httpStatus: number
  errorCode: string | null
  clientIp: string | null
  durationMs: number
  createdAt: string
}

export interface AuditPageResponse {
  total: number
  offset: number
  limit: number
  items: AuditLogItem[]
}
