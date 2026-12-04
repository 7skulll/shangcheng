import { useEffect, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { CheckCircle2, ExternalLink, RefreshCw, ShieldAlert, XCircle } from 'lucide-react'
import { Link, useParams } from 'react-router-dom'
import { orderApi, paymentApi } from '../../shared/api/endpoints'
import type { DemoPaymentActionResponse, PaymentResponse } from '../../shared/api/types'
import { BuyerAuthRequired } from '../../shared/components/BuyerAuthRequired'
import { StatusBadge } from '../../shared/components/StatusBadge'
import { useAuthStore } from '../../shared/store/authStore'
import { formatDateTime, formatFen } from '../../shared/utils/format'

export function DemoCashierPage() {
  const { orderNo = '' } = useParams()
  const session = useAuthStore((s) => s.session)
  const queryClient = useQueryClient()

  const [payment, setPayment] = useState<PaymentResponse | null>(null)
  const [lastAction, setLastAction] = useState<DemoPaymentActionResponse | null>(null)
  const [error, setError] = useState<string | null>(null)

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
      }
    },
    onError: (err) => setError(err instanceof Error ? err.message : '模拟支付失败'),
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
    },
    onError: (err) => setError(err instanceof Error ? err.message : '主动查单失败'),
  })

  if (!session) {
    return <BuyerAuthRequired title="进入收银台需要登录买家身份" />
  }

  const order = orderQuery.data
  const isPaid = order?.status === 'PAID' || payment?.paymentStatus === 'SUCCEEDED'

  return (
    <div className="max-w-2xl mx-auto space-y-6">
      <div className="rounded-2xl border border-slate-200 bg-white p-6 shadow-xs space-y-5">
        <div className="flex items-start justify-between gap-4">
          <div>
            <div className="inline-flex items-center gap-1.5 rounded-full bg-amber-50 border border-amber-200 text-amber-800 px-3 py-0.5 text-xs font-medium mb-2">
              演示收银台（{payment?.channel ?? 'TEST_PAY'}）· 不涉及真实资金
            </div>
            <h1 className="text-2xl font-bold text-slate-900">订单支付</h1>
          </div>
          <div className="text-right">
            <div className="text-xs text-slate-500">应付金额</div>
            <div className="text-3xl font-bold text-sky-700">
              {formatFen(payment?.amount ?? order?.payAmount, payment?.currency ?? order?.currency)}
            </div>
          </div>
        </div>

        <div className="rounded-xl bg-slate-50 p-4 space-y-2 text-sm">
          <div className="flex justify-between">
            <span className="text-slate-500">订单号</span>
            <span className="font-mono text-xs">{orderNo}</span>
          </div>
          <div className="flex justify-between">
            <span className="text-slate-500">支付单号</span>
            <span className="font-mono text-xs">{payment?.paymentNo ?? '生成中...'}</span>
          </div>
          <div className="flex justify-between">
            <span className="text-slate-500">订单状态 / 支付状态</span>
            <span className="flex items-center gap-2">
              <StatusBadge status={order?.status ?? payment?.orderStatus} />
              <StatusBadge status={payment?.paymentStatus} />
            </span>
          </div>
          {order?.expireAt && !isPaid && (
            <div className="flex justify-between">
              <span className="text-slate-500">支付截止时间</span>
              <span className="text-amber-700">{formatDateTime(order.expireAt)}</span>
            </div>
          )}
        </div>

        {error && (
          <div className="rounded-lg border border-rose-200 bg-rose-50 p-3 text-sm text-rose-700 flex items-center gap-2">
            <ShieldAlert className="w-4 h-4 shrink-0" />
            {error}
          </div>
        )}

        {isPaid ? (
          <div className="rounded-xl border border-emerald-200 bg-emerald-50 p-5 text-center space-y-3">
            <CheckCircle2 className="w-10 h-10 text-emerald-600 mx-auto" />
            <div className="font-semibold text-emerald-900 text-lg">支付已完成</div>
            <p className="text-sm text-emerald-800">
              库存已实扣，Outbox 异步事件已发出，稍后积分将自动到账。
            </p>
            <div className="flex items-center justify-center gap-3 pt-2">
              <Link
                to={`/shop/orders/${orderNo}`}
                className="rounded-lg bg-emerald-600 hover:bg-emerald-500 px-4 py-2 text-sm font-semibold text-white"
              >
                查看订单详情
              </Link>
              <Link
                to="/shop"
                className="rounded-lg border border-emerald-300 bg-white px-4 py-2 text-sm font-medium text-emerald-800 hover:bg-emerald-50"
              >
                继续逛商城
              </Link>
            </div>
          </div>
        ) : (
          <div className="space-y-3">
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <button
                type="button"
                disabled={!payment || confirmMutation.isPending}
                onClick={() => confirmMutation.mutate(true)}
                className="inline-flex items-center justify-center gap-2 rounded-xl bg-emerald-600 hover:bg-emerald-500 disabled:opacity-40 py-3 px-4 text-sm font-semibold text-white cursor-pointer"
              >
                <CheckCircle2 className="w-4 h-4" />
                模拟支付成功（触发签名回调）
              </button>

              <button
                type="button"
                disabled={!payment || failMutation.isPending}
                onClick={() => failMutation.mutate()}
                className="inline-flex items-center justify-center gap-2 rounded-xl bg-rose-600 hover:bg-rose-500 disabled:opacity-40 py-3 px-4 text-sm font-semibold text-white cursor-pointer"
              >
                <XCircle className="w-4 h-4" />
                模拟支付失败
              </button>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 pt-1">
              <button
                type="button"
                disabled={!payment || confirmMutation.isPending}
                onClick={() => confirmMutation.mutate(false)}
                className="rounded-xl border border-amber-300 bg-amber-50 hover:bg-amber-100 disabled:opacity-40 py-2.5 px-4 text-xs font-medium text-amber-900 cursor-pointer"
              >
                模拟付款但漏回调（演示查单/对账）
              </button>

              <button
                type="button"
                disabled={activeQueryMutation.isPending}
                onClick={() => activeQueryMutation.mutate()}
                className="inline-flex items-center justify-center gap-1.5 rounded-xl border border-slate-200 bg-white hover:bg-slate-50 py-2.5 px-4 text-xs font-medium text-slate-700 cursor-pointer"
              >
                <RefreshCw className="w-3.5 h-3.5" />
                主动向渠道查单同步状态
              </button>
            </div>

            {payment?.payUrl && (
              <div className="text-center pt-1">
                <a
                  href={payment.payUrl}
                  target="_blank"
                  rel="noreferrer"
                  className="inline-flex items-center gap-1 text-xs text-slate-500 hover:text-sky-600"
                >
                  打开后端独立 HTML 演示收银台页
                  <ExternalLink className="w-3 h-3" />
                </a>
              </div>
            )}
          </div>
        )}

        {lastAction && (
          <div className="rounded-lg bg-slate-900 text-slate-100 p-3 text-xs font-mono overflow-x-auto">
            <div className="text-slate-400 mb-1">最近一次演示渠道动作回执：</div>
            <pre>{JSON.stringify(lastAction, null, 2)}</pre>
          </div>
        )}
      </div>
    </div>
  )
}
