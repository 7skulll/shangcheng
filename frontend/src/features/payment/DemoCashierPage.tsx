import { useEffect, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  CheckCircle2,
  ChevronDown,
  Clock,
  ExternalLink,
  FlaskConical,
  RefreshCw,
  ShieldAlert,
  ShieldCheck,
  XCircle,
} from 'lucide-react'
import { Link, useParams } from 'react-router-dom'
import { orderApi, paymentApi } from '../../shared/api/endpoints'
import type { DemoPaymentActionResponse, PaymentResponse } from '../../shared/api/types'
import { BuyerAuthRequired } from '../../shared/components/BuyerAuthRequired'
import { StatusBadge } from '../../shared/components/StatusBadge'
import { StepBar } from '../../shared/components/ui/StepBar'
import { useAuthStore } from '../../shared/store/authStore'
import { toast } from '../../shared/store/toastStore'
import { formatDateTime, formatFen } from '../../shared/utils/format'

const CHECKOUT_STEPS = [
  { label: '购物车', hint: '确认商品与数量' },
  { label: '确认订单', hint: '地址与满减券' },
  { label: '收银台支付', hint: '演示渠道付款' },
  { label: '完成交易', hint: '实扣库存发积分' },
]

export function DemoCashierPage() {
  const { orderNo = '' } = useParams()
  const session = useAuthStore((s) => s.session)
  const queryClient = useQueryClient()

  const [payment, setPayment] = useState<PaymentResponse | null>(null)
  const [lastAction, setLastAction] = useState<DemoPaymentActionResponse | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [showLabTools, setShowLabTools] = useState(false)

  const orderQuery = useQuery({
    queryKey: ['order', orderNo],
    queryFn: () => orderApi.getDetail(orderNo),
    enabled: Boolean(session && orderNo),
  })

  const initiateMutation = useMutation({
    mutationFn: () => paymentApi.initiate(orderNo),
    onSuccess: (res) => {
      setPayment(res)
      setError(null)
      if (res.paymentStatus === 'SUCCEEDED') {
        queryClient.invalidateQueries({ queryKey: ['order', orderNo] })
        queryClient.invalidateQueries({ queryKey: ['orders'] })
      }
    },
    onError: (err) => setError(err instanceof Error ? err.message : '发起支付失败'),
  })

  useEffect(() => {
    if (session && orderNo && !payment && !initiateMutation.isPending && !initiateMutation.isError) {
      initiateMutation.mutate()
    }
  }, [session, orderNo, payment, initiateMutation])

  const confirmMutation = useMutation({
    mutationFn: (sendCallback: boolean) => {
      if (!payment) throw new Error('尚未生成支付单')
      return paymentApi.demoConfirm(payment.paymentNo, sendCallback)
    },
    onSuccess: (res) => {
      setLastAction(res)
      setError(null)
      queryClient.invalidateQueries({ queryKey: ['order', orderNo] })
      queryClient.invalidateQueries({ queryKey: ['orders'] })
      if (res.callbackSent) {
        paymentApi.query(orderNo).then(setPayment).catch(() => {})
        toast.success('模拟支付成功，签名回调已确认！')
      } else {
        toast.info('已模拟渠道收款但未发回调，可点击「主动查单」同步状态')
      }
    },
    onError: (err) => {
      const msg = err instanceof Error ? err.message : '模拟支付失败'
      setError(msg)
      toast.error(msg)
    },
  })

  const failMutation = useMutation({
    mutationFn: () => {
      if (!payment) throw new Error('尚未生成支付单')
      return paymentApi.demoFail(payment.paymentNo, true)
    },
    onSuccess: (res) => {
      setLastAction(res)
      setError(null)
      paymentApi.query(orderNo).then(setPayment).catch(() => {})
      queryClient.invalidateQueries({ queryKey: ['order', orderNo] })
      toast.info('已触发模拟支付失败回调')
    },
    onError: (err) => setError(err instanceof Error ? err.message : '模拟失败请求出错'),
  })

  const activeQueryMutation = useMutation({
    mutationFn: () => paymentApi.query(orderNo),
    onSuccess: (res) => {
      setPayment(res)
      setError(null)
      queryClient.invalidateQueries({ queryKey: ['order', orderNo] })
      queryClient.invalidateQueries({ queryKey: ['orders'] })
      toast.success('已完成主动查单并同步最新状态')
    },
    onError: (err) => setError(err instanceof Error ? err.message : '主动查单失败'),
  })

  if (!session) {
    return <BuyerAuthRequired title="进入收银台需要登录买家身份" />
  }

  const order = orderQuery.data
  const isPaid = order?.status === 'PAID' || payment?.paymentStatus === 'SUCCEEDED'

  return (
    <div className="max-w-3xl mx-auto space-y-6">
      <div className="rounded-2xl border border-border-warm bg-surface px-5 py-4 shadow-card">
        <StepBar steps={CHECKOUT_STEPS} current={isPaid ? 4 : 2} />
      </div>

      <div className="rounded-3xl border border-border-warm bg-surface p-6 sm:p-8 shadow-card space-y-6">
        {/* Header & Payable Amount */}
        <div className="flex flex-wrap items-start justify-between gap-4 border-b border-border-subtle pb-6">
          <div className="space-y-2">
            <div className="inline-flex items-center gap-1.5 rounded-full bg-amber-50 border border-amber-200/80 text-amber-800 px-3 py-0.5 text-xs font-medium">
              <ShieldCheck className="w-3.5 h-3.5" />
              演示收银台 ({payment?.channel ?? 'TEST_PAY'}) · 无真实资金扣款
            </div>
            <h1 className="text-2xl font-bold text-ink">订单收银台</h1>
            {order?.expireAt && !isPaid && (
              <div className="inline-flex items-center gap-1.5 text-xs text-amber-700 font-medium tabular-nums">
                <Clock className="w-3.5 h-3.5" />
                请在 {formatDateTime(order.expireAt)} 前完成支付，超时将自动关单释库
              </div>
            )}
          </div>

          <div className="text-left sm:text-right">
            <div className="text-xs text-ink-muted">应付金额</div>
            <div className="text-4xl font-extrabold text-brand tabular-nums mt-0.5">
              {formatFen(payment?.amount ?? order?.payAmount, payment?.currency ?? order?.currency)}
            </div>
          </div>
        </div>

        {/* Order & Payment Info */}
        <div className="rounded-2xl bg-surface-muted/65 border border-border-subtle p-4 space-y-2.5 text-sm">
          <div className="flex justify-between gap-3">
            <span className="text-ink-muted">订单号</span>
            <span className="font-mono text-xs text-ink">{orderNo}</span>
          </div>
          <div className="flex justify-between gap-3">
            <span className="text-ink-muted">支付单号</span>
            <span className="font-mono text-xs text-ink">{payment?.paymentNo ?? '生成中...'}</span>
          </div>
          <div className="flex justify-between items-center gap-3">
            <span className="text-ink-muted">当前状态</span>
            <span className="flex items-center gap-2">
              <StatusBadge status={order?.status ?? payment?.orderStatus} />
              <StatusBadge status={payment?.paymentStatus} />
            </span>
          </div>
        </div>

        {error && (
          <div className="rounded-2xl border border-rose-200 bg-rose-50 p-3.5 text-sm text-rose-700 flex items-center gap-2">
            <ShieldAlert className="w-4 h-4 shrink-0" />
            {error}
          </div>
        )}

        {isPaid ? (
          <div className="rounded-3xl border border-emerald-200 bg-gradient-to-b from-emerald-50/90 to-white p-7 text-center space-y-3">
            <div className="w-14 h-14 mx-auto rounded-2xl bg-emerald-100 text-emerald-600 flex items-center justify-center">
              <CheckCircle2 className="w-8 h-8" />
            </div>
            <div className="font-bold text-emerald-950 text-xl">支付已完成</div>
            <p className="text-sm text-emerald-800/90 max-w-md mx-auto leading-relaxed">
              库存已实扣，Outbox 异步事件已发出，稍后积分将自动发放至您的账户。
            </p>
            <div className="flex flex-wrap items-center justify-center gap-3 pt-3">
              <Link
                to={`/shop/orders/${orderNo}`}
                className="rounded-full bg-brand hover:bg-brand-hover px-6 py-2.5 text-sm font-semibold text-white shadow-xs"
              >
                查看订单详情
              </Link>
              <Link
                to="/shop"
                className="rounded-full border border-border-warm bg-surface hover:bg-surface-muted px-6 py-2.5 text-sm font-medium text-ink"
              >
                继续逛商城
              </Link>
            </div>
          </div>
        ) : (
          <div className="space-y-4">
            {/* Primary Normal Payment Action */}
            <div className="flex flex-col sm:flex-row gap-3">
              <button
                type="button"
                disabled={!payment || confirmMutation.isPending}
                onClick={() => confirmMutation.mutate(true)}
                className="flex-1 inline-flex items-center justify-center gap-2 rounded-full bg-brand hover:bg-brand-hover disabled:opacity-40 py-3.5 px-6 text-sm font-semibold text-white shadow-xs cursor-pointer"
              >
                <CheckCircle2 className="w-4 h-4" />
                {confirmMutation.isPending ? '正在确认支付...' : '确认支付（模拟成功并触发签名回调）'}
              </button>

              <button
                type="button"
                disabled={activeQueryMutation.isPending}
                onClick={() => activeQueryMutation.mutate()}
                className="inline-flex items-center justify-center gap-1.5 rounded-full border border-border-warm bg-surface hover:bg-surface-muted py-3.5 px-5 text-sm font-medium text-ink cursor-pointer"
              >
                <RefreshCw className={`w-4 h-4 ${activeQueryMutation.isPending ? 'animate-spin' : ''}`} />
                主动查单
              </button>
            </div>

            {/* Collapsible Demo / Fault-Injection Controls */}
            <div className="rounded-2xl border border-border-warm bg-surface-muted/40 overflow-hidden">
              <button
                type="button"
                onClick={() => setShowLabTools((v) => !v)}
                className="w-full px-4 py-3 flex items-center justify-between text-xs font-medium text-ink-secondary hover:text-ink cursor-pointer"
              >
                <span className="inline-flex items-center gap-1.5">
                  <FlaskConical className="w-3.5 h-3.5 text-amber-600" />
                  异常与对账演练工具（模拟失败 / 漏回调 / 后端独立收银台）
                </span>
                <ChevronDown
                  className={`w-4 h-4 transition-transform ${showLabTools ? 'rotate-180' : ''}`}
                />
              </button>

              {showLabTools && (
                <div className="px-4 pb-4 pt-1 border-t border-border-subtle space-y-3">
                  <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5 pt-2">
                    <button
                      type="button"
                      disabled={!payment || confirmMutation.isPending}
                      onClick={() => confirmMutation.mutate(false)}
                      className="rounded-xl border border-amber-300/80 bg-amber-50 hover:bg-amber-100 disabled:opacity-40 py-2.5 px-4 text-xs font-medium text-amber-900 cursor-pointer"
                    >
                      模拟付款但漏回调（演示查单/对账）
                    </button>

                    <button
                      type="button"
                      disabled={!payment || failMutation.isPending}
                      onClick={() => failMutation.mutate()}
                      className="inline-flex items-center justify-center gap-1.5 rounded-xl border border-rose-200 bg-rose-50 hover:bg-rose-100 disabled:opacity-40 py-2.5 px-4 text-xs font-semibold text-rose-700 cursor-pointer"
                    >
                      <XCircle className="w-3.5 h-3.5" />
                      模拟支付失败
                    </button>
                  </div>

                  {payment?.payUrl && (
                    <div className="text-center">
                      <a
                        href={payment.payUrl}
                        target="_blank"
                        rel="noreferrer"
                        className="inline-flex items-center gap-1 text-xs text-ink-muted hover:text-brand"
                      >
                        打开后端独立 HTML 演示收银台页
                        <ExternalLink className="w-3 h-3" />
                      </a>
                    </div>
                  )}
                </div>
              )}
            </div>
          </div>
        )}

        {lastAction && (
          <div className="rounded-2xl bg-[#1E1B18] text-stone-100 p-4 text-xs font-mono overflow-x-auto">
            <div className="text-stone-400 mb-1.5">最近一次演示渠道动作回执：</div>
            <pre>{JSON.stringify(lastAction, null, 2)}</pre>
          </div>
        )}
      </div>
    </div>
  )
}
