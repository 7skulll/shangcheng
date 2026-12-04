import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, CheckCircle2, CreditCard, MapPin, RotateCcw, Star, Truck } from 'lucide-react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { aftersaleApi, orderApi } from '../../shared/api/endpoints'
import type { AftersaleType, OrderStatus } from '../../shared/api/types'
import { BuyerAuthRequired } from '../../shared/components/BuyerAuthRequired'
import { StatusBadge } from '../../shared/components/StatusBadge'
import { ProductVisual } from '../../shared/components/ui/ProductVisual'
import { ListCardSkeleton } from '../../shared/components/ui/Skeleton'
import { StepBar } from '../../shared/components/ui/StepBar'
import { useAuthStore } from '../../shared/store/authStore'
import { toast } from '../../shared/store/toastStore'
import { formatDateTime, formatFen } from '../../shared/utils/format'

function getOrderStepIndex(status: OrderStatus): number {
  switch (status) {
    case 'PENDING_PAYMENT':
      return 1
    case 'PAID':
      return 2
    case 'SHIPPED':
      return 3
    case 'COMPLETED':
      return 4
    default:
      return 0
  }
}

export function OrderDetailPage() {
  const { orderNo = '' } = useParams()
  const session = useAuthStore((s) => s.session)
  const queryClient = useQueryClient()
  const navigate = useNavigate()

  const [aftersaleReason, setAftersaleReason] = useState('')
  const [showAftersaleForm, setShowAftersaleForm] = useState(false)
  const [reviewForms, setReviewForms] = useState<
    Record<number, { rating: number; content: string; submitted?: boolean }>
  >({})

  const orderQuery = useQuery({
    queryKey: ['order', orderNo],
    queryFn: () => orderApi.getDetail(orderNo),
    enabled: Boolean(session && orderNo),
  })

  const order = orderQuery.data

  const shipmentQuery = useQuery({
    queryKey: ['shipment', orderNo],
    queryFn: () => orderApi.getShipment(orderNo),
    enabled: Boolean(session && order && (order.status === 'SHIPPED' || order.status === 'COMPLETED')),
    retry: false,
  })

  const confirmReceiptMutation = useMutation({
    mutationFn: () => orderApi.confirmReceipt(orderNo),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['order', orderNo] })
      queryClient.invalidateQueries({ queryKey: ['orders'] })
      toast.success('已确认收货，订单已完成！现在可发表商品评价或申请售后。')
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '确认收货失败'),
  })

  const applyAftersaleMutation = useMutation({
    mutationFn: (type: AftersaleType) =>
      aftersaleApi.apply({
        orderNo,
        type,
        reason: aftersaleReason.trim() || '买家申请售后演示',
      }),
    onSuccess: (res) => {
      queryClient.invalidateQueries({ queryKey: ['order', orderNo] })
      queryClient.invalidateQueries({ queryKey: ['aftersales', 'my'] })
      setShowAftersaleForm(false)
      toast.success(`售后申请已提交（工单号 ${res.aftersaleNo}）`)
      setTimeout(() => navigate('/shop/aftersales'), 700)
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '提交售后失败'),
  })

  const submitReviewMutation = useMutation({
    mutationFn: ({
      orderItemId,
      rating,
      content,
    }: {
      orderItemId: number
      rating: number
      content: string
    }) => orderApi.submitReview(orderNo, orderItemId, rating, content),
    onSuccess: (_res, vars) => {
      setReviewForms((prev) => ({
        ...prev,
        [vars.orderItemId]: { rating: vars.rating, content: vars.content, submitted: true },
      }))
      toast.success('评价发表成功！可在商品详情页查看该条评价。')
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '发表评价失败'),
  })

  if (!session) {
    return <BuyerAuthRequired title="查看订单详情需要登录买家身份" />
  }

  if (orderQuery.isLoading) {
    return <ListCardSkeleton rows={3} />
  }

  if (orderQuery.isError || !order) {
    return (
      <div className="rounded-2xl border border-rose-200 bg-rose-50 p-6 text-sm text-rose-700">
        {orderQuery.error instanceof Error ? orderQuery.error.message : '订单不存在或无权访问'}
      </div>
    )
  }

  const canApplyRefundOnly =
    order.status === 'PAID' && order.refundStatus === 'NONE' && !order.activeAftersaleNo
  const canApplyReturnRefund =
    order.status === 'COMPLETED' && order.refundStatus === 'NONE' && !order.activeAftersaleNo
  const aftersaleType: AftersaleType | null = canApplyRefundOnly
    ? 'REFUND_ONLY'
    : canApplyReturnRefund
      ? 'RETURN_AND_REFUND'
      : null

  const orderSteps = [
    { label: '提交订单', hint: formatDateTime(order.createdAt) },
    { label: '完成支付', hint: order.paidAt ? formatDateTime(order.paidAt) : '待支付' },
    { label: '商家发货', hint: order.shippedAt ? formatDateTime(order.shippedAt) : '待发货' },
    { label: '确认收货', hint: order.completedAt ? formatDateTime(order.completedAt) : '待收货' },
  ]

  return (
    <div className="max-w-4xl mx-auto space-y-6">
      <Link
        to="/shop/orders"
        className="inline-flex items-center gap-1.5 text-sm font-medium text-ink-secondary hover:text-brand-strong"
      >
        <ArrowLeft className="w-4 h-4" />
        返回我的订单
      </Link>

      {/* Order Status Header + Timeline */}
      <section className="rounded-3xl border border-border-warm bg-surface p-6 sm:p-7 shadow-card space-y-6">
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div className="space-y-1.5">
            <div className="text-xs text-ink-muted font-mono">订单号：{order.orderNo}</div>
            <div className="flex flex-wrap items-center gap-2">
              <StatusBadge status={order.status} />
              {order.refundStatus !== 'NONE' && <StatusBadge status={order.refundStatus} />}
              {order.activeAftersaleNo && (
                <Link
                  to="/shop/aftersales"
                  className="rounded-full bg-brand-soft border border-brand-border px-2.5 py-0.5 text-xs font-mono text-brand-strong hover:underline"
                >
                  售后单：{order.activeAftersaleNo}
                </Link>
              )}
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            {order.status === 'PENDING_PAYMENT' && (
              <Link
                to={`/shop/pay/${order.orderNo}`}
                className="inline-flex items-center gap-1.5 rounded-full bg-brand hover:bg-brand-hover px-5 py-2.5 text-sm font-semibold text-white shadow-xs"
              >
                <CreditCard className="w-4 h-4" />
                前往演示收银台
              </Link>
            )}
            {order.status === 'SHIPPED' && (
              <button
                type="button"
                disabled={confirmReceiptMutation.isPending}
                onClick={() => confirmReceiptMutation.mutate()}
                className="inline-flex items-center gap-1.5 rounded-full bg-emerald-600 hover:bg-emerald-500 px-5 py-2.5 text-sm font-semibold text-white shadow-xs cursor-pointer"
              >
                <CheckCircle2 className="w-4 h-4" />
                确认收货
              </button>
            )}
            {aftersaleType && (
              <button
                type="button"
                onClick={() => setShowAftersaleForm((v) => !v)}
                className="inline-flex items-center gap-1.5 rounded-full border border-amber-300 bg-amber-50 hover:bg-amber-100 px-4 py-2 text-sm font-medium text-amber-900 cursor-pointer"
              >
                <RotateCcw className="w-4 h-4" />
                {aftersaleType === 'REFUND_ONLY' ? '申请仅退款' : '申请退货退款'}
              </button>
            )}
          </div>
        </div>

        {order.status !== 'CLOSED' && (
          <div className="border-t border-border-subtle pt-5">
            <StepBar steps={orderSteps} current={getOrderStepIndex(order.status)} />
          </div>
        )}

        {showAftersaleForm && aftersaleType && (
          <div className="rounded-2xl border border-amber-200 bg-amber-50/70 p-4 space-y-3">
            <div className="text-sm font-semibold text-amber-950">
              发起{aftersaleType === 'REFUND_ONLY' ? '仅退款（未发货整单退）' : '退货退款（已收货整单退）'}
            </div>
            <input
              value={aftersaleReason}
              onChange={(e) => setAftersaleReason(e.target.value)}
              placeholder="请填写售后原因（例如：拍错了 / 商品不合适）"
              className="w-full rounded-xl border border-border-warm bg-surface px-3.5 py-2.5 text-sm focus:outline-none focus:border-brand"
            />
            <div className="flex items-center gap-2">
              <button
                type="button"
                disabled={applyAftersaleMutation.isPending}
                onClick={() => applyAftersaleMutation.mutate(aftersaleType)}
                className="rounded-full bg-brand hover:bg-brand-hover px-5 py-2 text-xs font-semibold text-white cursor-pointer"
              >
                确认提交售后
              </button>
              <button
                type="button"
                onClick={() => setShowAftersaleForm(false)}
                className="rounded-full border border-border-warm bg-surface px-4 py-2 text-xs text-ink-secondary hover:text-ink cursor-pointer"
              >
                取消
              </button>
            </div>
          </div>
        )}
      </section>

      {/* Address & Shipment */}
      {(order.address || shipmentQuery.data) && (
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          {order.address && (
            <div className="rounded-3xl border border-border-warm bg-surface p-5 shadow-card space-y-2">
              <div className="flex items-center gap-2 font-bold text-ink text-sm">
                <MapPin className="w-4 h-4 text-brand" />
                收货地址快照
              </div>
              <div className="text-sm font-medium text-ink">
                {order.address.receiverName}{' '}
                <span className="text-ink-secondary font-normal tabular-nums">
                  {order.address.receiverPhone}
                </span>
              </div>
              <div className="text-xs text-ink-secondary leading-relaxed">
                {order.address.receiverAddress}
              </div>
            </div>
          )}

          {shipmentQuery.data && (
            <div className="rounded-3xl border border-border-warm bg-surface p-5 shadow-card space-y-2">
              <div className="flex items-center gap-2 font-bold text-ink text-sm">
                <Truck className="w-4 h-4 text-brand" />
                物流信息
              </div>
              <div className="text-sm text-ink">
                承运商：<strong>{shipmentQuery.data.carrier}</strong>
              </div>
              <div className="text-xs text-ink-secondary">
                运单号：<span className="font-mono text-ink">{shipmentQuery.data.trackingNo}</span>
              </div>
            </div>
          )}
        </div>
      )}

      {/* Items & Inline Reviews */}
      <section className="rounded-3xl border border-border-warm bg-surface p-6 shadow-card space-y-4">
        <div className="font-bold text-ink text-base">商品明细</div>
        <div className="divide-y divide-border-subtle">
          {order.items.map((item) => {
            const rf = reviewForms[item.orderItemId] ?? { rating: 5, content: '' }
            return (
              <div key={item.skuId} className="py-4 first:pt-0 space-y-3">
                <div className="flex items-center justify-between gap-3 text-sm">
                  <div className="flex items-center gap-3 min-w-0">
                    <ProductVisual
                      productId={item.skuId}
                      name={item.productName}
                      size="sm"
                      className="w-12 h-12 rounded-xl shrink-0"
                    />
                    <div className="min-w-0">
                      <div className="font-semibold text-ink truncate">{item.productName}</div>
                      <div className="text-xs text-ink-secondary mt-0.5 tabular-nums">
                        {item.skuName} · 单价 {formatFen(item.unitPrice, order.currency)} × {item.quantity}
                      </div>
                    </div>
                  </div>
                  <div className="font-bold text-ink tabular-nums shrink-0">
                    {formatFen(item.lineAmount, order.currency)}
                  </div>
                </div>

                {order.status === 'COMPLETED' && (
                  <div className="rounded-2xl bg-surface-muted/65 border border-border-subtle p-3.5">
                    {rf.submitted ? (
                      <div className="inline-flex items-center gap-1.5 text-xs text-emerald-700 font-semibold">
                        <CheckCircle2 className="w-4 h-4" />
                        该商品明细已提交评价
                      </div>
                    ) : (
                      <div className="flex flex-wrap items-center gap-2.5">
                        <div className="flex items-center gap-0.5" role="group" aria-label="评分">
                          {[1, 2, 3, 4, 5].map((star) => (
                            <button
                              key={star}
                              type="button"
                              onClick={() =>
                                setReviewForms((prev) => ({
                                  ...prev,
                                  [item.orderItemId]: { ...rf, rating: star },
                                }))
                              }
                              className="p-0.5 cursor-pointer"
                              title={`${star} 星`}
                            >
                              <Star
                                className={`w-4 h-4 ${
                                  star <= rf.rating
                                    ? 'fill-amber-400 text-amber-400'
                                    : 'text-stone-300'
                                }`}
                              />
                            </button>
                          ))}
                        </div>
                        <input
                          value={rf.content}
                          onChange={(e) =>
                            setReviewForms((prev) => ({
                              ...prev,
                              [item.orderItemId]: { ...rf, content: e.target.value },
                            }))
                          }
                          placeholder="写下您对商品的使用评价..."
                          className="flex-1 min-w-44 rounded-full border border-border-warm bg-surface px-3.5 py-1.5 text-xs focus:outline-none focus:border-brand"
                        />
                        <button
                          type="button"
                          disabled={submitReviewMutation.isPending}
                          onClick={() =>
                            submitReviewMutation.mutate({
                              orderItemId: item.orderItemId,
                              rating: rf.rating,
                              content: rf.content.trim() || '好评！',
                            })
                          }
                          className="rounded-full bg-brand hover:bg-brand-hover px-4 py-1.5 text-xs font-semibold text-white cursor-pointer"
                        >
                          发表评价
                        </button>
                      </div>
                    )}
                  </div>
                )}
              </div>
            )
          })}
        </div>

        <div className="border-t border-border-subtle pt-4 space-y-1.5 text-sm text-right tabular-nums">
          <div className="text-ink-secondary">
            商品总额：{formatFen(order.totalAmount, order.currency)}
          </div>
          {order.discountAmount > 0 && (
            <div className="text-emerald-600 font-medium">
              优惠抵扣：-{formatFen(order.discountAmount, order.currency)}
            </div>
          )}
          <div className="text-xl font-bold text-brand pt-1">
            实付金额：{formatFen(order.payAmount, order.currency)}
          </div>
          {order.refundedAmount > 0 && (
            <div className="text-purple-700 font-medium">
              已退金额：{formatFen(order.refundedAmount, order.currency)}
            </div>
          )}
        </div>
      </section>
    </div>
  )
}
