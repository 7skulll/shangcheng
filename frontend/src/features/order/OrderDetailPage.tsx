import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, CheckCircle2, CreditCard, MapPin, RotateCcw, Star, Truck } from 'lucide-react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { aftersaleApi, orderApi } from '../../shared/api/endpoints'
import { BuyerAuthRequired } from '../../shared/components/BuyerAuthRequired'
import { StatusBadge } from '../../shared/components/StatusBadge'
import { useAuthStore } from '../../shared/store/authStore'
import { formatDateTime, formatFen } from '../../shared/utils/format'

export function OrderDetailPage() {
  const { orderNo = '' } = useParams()
  const session = useAuthStore((s) => s.session)
  const queryClient = useQueryClient()
  const navigate = useNavigate()

  const [notice, setNotice] = useState<{ type: 'ok' | 'err'; text: string } | null>(null)
  const [aftersaleReason, setAftersaleReason] = useState('')
  const [showAftersaleForm, setShowAftersaleForm] = useState(false)
  const [reviewForms, setReviewForms] = useState<Record<number, { rating: number; content: string; submitted?: boolean }>>({})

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
      setNotice({ type: 'ok', text: '已确认收货，订单已完成。现在可以对商品发表评价或申请退货退款。' })
    },
    onError: (err) => setNotice({ type: 'err', text: err instanceof Error ? err.message : '确认收货失败' }),
  })

  const applyAftersaleMutation = useMutation({
    mutationFn: (type: 'REFUND_ONLY' | 'RETURN_REFUND') =>
      aftersaleApi.apply({
        orderNo,
        type,
        reason: aftersaleReason.trim() || '买家申请售后演示',
      }),
    onSuccess: (res) => {
      queryClient.invalidateQueries({ queryKey: ['order', orderNo] })
      queryClient.invalidateQueries({ queryKey: ['aftersales', 'my'] })
      setShowAftersaleForm(false)
      setNotice({ type: 'ok', text: `售后申请已提交（工单号 ${res.aftersaleNo}），正在跳转售后中心...` })
      setTimeout(() => navigate('/shop/aftersales'), 800)
    },
    onError: (err) => setNotice({ type: 'err', text: err instanceof Error ? err.message : '提交售后失败' }),
  })

  const submitReviewMutation = useMutation({
    mutationFn: ({ orderItemId, rating, content }: { orderItemId: number; rating: number; content: string }) =>
      orderApi.submitReview(orderNo, orderItemId, rating, content),
    onSuccess: (_res, vars) => {
      setReviewForms((prev) => ({
        ...prev,
        [vars.orderItemId]: { rating: vars.rating, content: vars.content, submitted: true },
      }))
      setNotice({ type: 'ok', text: '评价发表成功！可在商品详情页查看该条评价。' })
    },
    onError: (err) => setNotice({ type: 'err', text: err instanceof Error ? err.message : '发表评价失败' }),
  })

  if (!session) {
    return <BuyerAuthRequired title="查看订单详情需要登录买家身份" />
  }

  if (orderQuery.isLoading) {
    return <div className="rounded-xl border border-slate-200 bg-white p-8 text-sm text-slate-500">加载订单详情中...</div>
  }

  if (orderQuery.isError || !order) {
    return (
      <div className="rounded-xl border border-rose-200 bg-rose-50 p-6 text-sm text-rose-700">
        {orderQuery.error instanceof Error ? orderQuery.error.message : '订单不存在或无权访问'}
      </div>
    )
  }

  const canApplyRefundOnly =
    order.status === 'PAID' && order.refundStatus === 'NONE' && !order.activeAftersaleNo
  const canApplyReturnRefund =
    order.status === 'COMPLETED' && order.refundStatus === 'NONE' && !order.activeAftersaleNo
  const aftersaleType: 'REFUND_ONLY' | 'RETURN_REFUND' | null = canApplyRefundOnly
    ? 'REFUND_ONLY'
    : canApplyReturnRefund
      ? 'RETURN_REFUND'
      : null

  return (
    <div className="max-w-4xl mx-auto space-y-6">
      <Link to="/shop/orders" className="inline-flex items-center gap-1 text-sm text-slate-600 hover:text-slate-900">
        <ArrowLeft className="w-4 h-4" />
        返回我的订单
      </Link>

      {notice && (
        <div
          className={`rounded-lg border px-4 py-3 text-sm ${
            notice.type === 'ok'
              ? 'border-emerald-200 bg-emerald-50 text-emerald-800'
              : 'border-rose-200 bg-rose-50 text-rose-700'
          }`}
        >
          {notice.text}
        </div>
      )}

      <div className="rounded-xl border border-slate-200 bg-white p-6 space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <div className="text-xs text-slate-500 font-mono">订单号：{order.orderNo}</div>
            <div className="flex items-center gap-2 mt-1">
              <StatusBadge status={order.status} />
              {order.refundStatus !== 'NONE' && <StatusBadge status={order.refundStatus} />}
              {order.activeAftersaleNo && (
                <Link to="/shop/aftersales" className="text-xs text-sky-600 hover:underline font-mono">
                  售后单：{order.activeAftersaleNo}
                </Link>
              )}
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            {order.status === 'PENDING_PAYMENT' && (
              <Link
                to={`/shop/pay/${order.orderNo}`}
                className="inline-flex items-center gap-1.5 rounded-lg bg-sky-600 hover:bg-sky-500 px-4 py-2 text-sm font-semibold text-white"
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
                className="inline-flex items-center gap-1.5 rounded-lg bg-emerald-600 hover:bg-emerald-500 px-4 py-2 text-sm font-semibold text-white cursor-pointer"
              >
                <CheckCircle2 className="w-4 h-4" />
                确认收货
              </button>
            )}
            {aftersaleType && (
              <button
                type="button"
                onClick={() => setShowAftersaleForm((v) => !v)}
                className="inline-flex items-center gap-1.5 rounded-lg border border-amber-300 bg-amber-50 hover:bg-amber-100 px-3.5 py-2 text-sm font-medium text-amber-900 cursor-pointer"
              >
                <RotateCcw className="w-4 h-4" />
                {aftersaleType === 'REFUND_ONLY' ? '申请仅退款' : '申请退货退款'}
              </button>
            )}
          </div>
        </div>

        {showAftersaleForm && aftersaleType && (
          <div className="rounded-lg border border-amber-200 bg-amber-50/50 p-4 space-y-3">
            <div className="text-sm font-semibold text-amber-950">
              发起{aftersaleType === 'REFUND_ONLY' ? '仅退款（未发货整单退）' : '退货退款（已收货整单退）'}
            </div>
            <input
              value={aftersaleReason}
              onChange={(e) => setAftersaleReason(e.target.value)}
              placeholder="请填写售后原因（例如：拍错了 / 商品不合适）"
              className="w-full rounded-lg border border-slate-200 bg-white px-3 py-2 text-sm"
            />
            <div className="flex items-center gap-2">
              <button
                type="button"
                disabled={applyAftersaleMutation.isPending}
                onClick={() => applyAftersaleMutation.mutate(aftersaleType)}
                className="rounded-lg bg-amber-600 hover:bg-amber-500 px-4 py-1.5 text-xs font-semibold text-white cursor-pointer"
              >
                确认提交售后
              </button>
              <button
                type="button"
                onClick={() => setShowAftersaleForm(false)}
                className="rounded-lg border border-slate-200 bg-white px-3 py-1.5 text-xs text-slate-600 cursor-pointer"
              >
                取消
              </button>
            </div>
          </div>
        )}

        <div className="grid grid-cols-2 sm:grid-cols-4 gap-3 text-xs text-slate-500 border-t border-slate-100 pt-4">
          <div>下单时间：{formatDateTime(order.createdAt)}</div>
          <div>支付时间：{formatDateTime(order.paidAt)}</div>
          <div>发货时间：{formatDateTime(order.shippedAt)}</div>
          <div>完成时间：{formatDateTime(order.completedAt)}</div>
        </div>
      </div>

      {order.address && (
        <div className="rounded-xl border border-slate-200 bg-white p-5 space-y-1">
          <div className="flex items-center gap-2 font-semibold text-slate-900 text-sm">
            <MapPin className="w-4 h-4 text-sky-600" />
            收货地址快照
          </div>
          <div className="text-sm text-slate-700 pl-6">
            {order.address.receiverName} ({order.address.receiverPhone}) — {order.address.receiverAddress}
          </div>
        </div>
      )}

      {shipmentQuery.data && (
        <div className="rounded-xl border border-slate-200 bg-white p-5 space-y-1">
          <div className="flex items-center gap-2 font-semibold text-slate-900 text-sm">
            <Truck className="w-4 h-4 text-sky-600" />
            物流信息
          </div>
          <div className="text-sm text-slate-700 pl-6">
            承运商：<strong>{shipmentQuery.data.carrier}</strong> · 运单号：
            <span className="font-mono ml-1">{shipmentQuery.data.trackingNo}</span>
          </div>
        </div>
      )}

      <div className="rounded-xl border border-slate-200 bg-white p-5 space-y-3">
        <div className="font-semibold text-slate-900 text-sm">商品明细</div>
        <div className="divide-y divide-slate-100">
          {order.items.map((item) => {
            const rf = reviewForms[item.orderItemId] ?? { rating: 5, content: '' }
            return (
              <div key={item.skuId} className="py-3 space-y-2">
                <div className="flex items-center justify-between text-sm">
                  <div>
                    <div className="font-medium text-slate-900">{item.productName}</div>
                    <div className="text-xs text-slate-500">
                      {item.skuName} · 单价 {formatFen(item.unitPrice, order.currency)} × {item.quantity}
                    </div>
                  </div>
                  <div className="font-semibold text-slate-900">{formatFen(item.lineAmount, order.currency)}</div>
                </div>

                {order.status === 'COMPLETED' && (
                  <div className="rounded-lg bg-slate-50 p-3 space-y-2">
                    {rf.submitted ? (
                      <div className="text-xs text-emerald-700 font-medium">✓ 该商品明细已提交评价</div>
                    ) : (
                      <div className="flex flex-wrap items-center gap-2">
                        <span className="inline-flex items-center gap-1 text-xs text-slate-600">
                          <Star className="w-3.5 h-3.5 text-amber-500" />
                          评分
                        </span>
                        <select
                          value={rf.rating}
                          onChange={(e) =>
                            setReviewForms((prev) => ({
                              ...prev,
                              [item.orderItemId]: { ...rf, rating: Number(e.target.value) },
                            }))
                          }
                          className="rounded border border-slate-200 bg-white px-2 py-1 text-xs"
                        >
                          {[5, 4, 3, 2, 1].map((n) => (
                            <option key={n} value={n}>
                              {n} 星
                            </option>
                          ))}
                        </select>
                        <input
                          value={rf.content}
                          onChange={(e) =>
                            setReviewForms((prev) => ({
                              ...prev,
                              [item.orderItemId]: { ...rf, content: e.target.value },
                            }))
                          }
                          placeholder="写下您对商品的使用评价..."
                          className="flex-1 min-w-44 rounded border border-slate-200 bg-white px-2.5 py-1 text-xs"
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
                          className="rounded bg-indigo-600 hover:bg-indigo-500 px-3 py-1 text-xs font-semibold text-white cursor-pointer"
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

        <div className="border-t border-slate-100 pt-3 space-y-1 text-sm text-right">
          <div className="text-slate-500">商品总额：{formatFen(order.totalAmount, order.currency)}</div>
          {order.discountAmount > 0 && (
            <div className="text-emerald-600">优惠抵扣：-{formatFen(order.discountAmount, order.currency)}</div>
          )}
          <div className="text-lg font-bold text-sky-700">实付金额：{formatFen(order.payAmount, order.currency)}</div>
          {order.refundedAmount > 0 && (
            <div className="text-purple-700">已退金额：{formatFen(order.refundedAmount, order.currency)}</div>
          )}
        </div>
      </div>
    </div>
  )
}
