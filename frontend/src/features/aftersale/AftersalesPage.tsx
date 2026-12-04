import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { RefreshCw, Truck } from 'lucide-react'
import { Link } from 'react-router-dom'
import { aftersaleApi } from '../../shared/api/endpoints'
import { BuyerAuthRequired } from '../../shared/components/BuyerAuthRequired'
import { StatusBadge } from '../../shared/components/StatusBadge'
import { useAuthStore } from '../../shared/store/authStore'
import { formatDateTime, formatFen } from '../../shared/utils/format'

export function AftersalesPage() {
  const session = useAuthStore((s) => s.session)
  const queryClient = useQueryClient()

  const [shippingForm, setShippingForm] = useState<Record<string, { carrier: string; trackingNo: string }>>({})
  const [notice, setNotice] = useState<{ type: 'ok' | 'err'; text: string } | null>(null)

  const listQuery = useQuery({
    queryKey: ['aftersales', 'my'],
    queryFn: () => aftersaleApi.listMy(),
    enabled: Boolean(session),
  })

  const returnShipmentMutation = useMutation({
    mutationFn: ({ aftersaleNo, carrier, trackingNo }: { aftersaleNo: string; carrier: string; trackingNo: string }) =>
      aftersaleApi.submitReturnShipment(aftersaleNo, carrier, trackingNo),
    onSuccess: (res) => {
      queryClient.invalidateQueries({ queryKey: ['aftersales', 'my'] })
      setNotice({ type: 'ok', text: `已登记退货物流（售后单 ${res.aftersaleNo}），等待管理员验收。` })
    },
    onError: (err) => setNotice({ type: 'err', text: err instanceof Error ? err.message : '登记退货物流失败' }),
  })

  if (!session) {
    return <BuyerAuthRequired title="查看售后进度需要登录买家身份" />
  }

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-2xl font-bold text-slate-900">售后中心</h1>
          <p className="text-sm text-slate-500 mt-1">
            在「订单详情」发起仅退款或退货退款，审核通过后可在此登记退货物流单号
          </p>
        </div>
        <button
          type="button"
          onClick={() => listQuery.refetch()}
          className="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 bg-white px-3 py-1.5 text-sm font-medium text-slate-700 hover:bg-slate-50 cursor-pointer"
        >
          <RefreshCw className="w-4 h-4" />
          刷新
        </button>
      </div>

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

      {(listQuery.data ?? []).length === 0 ? (
        <div className="rounded-xl border border-slate-200 bg-white p-8 text-center text-sm text-slate-500">
          暂无售后工单。您可以在 <Link to="/shop/orders" className="text-sky-600 underline">我的订单</Link> 中对已支付或已完成的订单发起售后。
        </div>
      ) : (
        <div className="space-y-4">
          {listQuery.data?.map((ticket) => {
            const form = shippingForm[ticket.aftersaleNo] ?? { carrier: 'SF', trackingNo: '' }
            const needsReturnShipment = ticket.status === 'RETURN_PENDING' && !ticket.returnShipment
            return (
              <div key={ticket.aftersaleNo} className="rounded-xl border border-slate-200 bg-white p-5 space-y-3">
                <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-100 pb-3">
                  <div className="flex items-center gap-3 text-sm">
                    <span className="font-mono text-xs font-semibold text-slate-800">{ticket.aftersaleNo}</span>
                    <span className="rounded bg-slate-100 px-2 py-0.5 text-xs text-slate-600">
                      {ticket.type === 'REFUND_ONLY' ? '仅退款' : '退货退款'}
                    </span>
                    <Link to={`/shop/orders/${ticket.orderNo}`} className="text-xs text-sky-600 hover:underline font-mono">
                      订单 {ticket.orderNo}
                    </Link>
                  </div>
                  <StatusBadge status={ticket.status} />
                </div>

                <div className="grid grid-cols-1 sm:grid-cols-3 gap-2 text-sm text-slate-600">
                  <div>
                    预计退款：<strong className="text-purple-700">{formatFen(ticket.refundAmount, ticket.currency)}</strong>
                  </div>
                  <div>申请原因：{ticket.reason || '—'}</div>
                  <div className="text-xs text-slate-400">申请时间：{formatDateTime(ticket.createdAt)}</div>
                </div>

                {ticket.reviewNote && (
                  <div className="text-xs text-slate-600 bg-slate-50 rounded-lg px-3 py-2">
                    审核备注：{ticket.reviewNote}
                  </div>
                )}

                {ticket.returnShipment && (
                  <div className="text-xs text-sky-800 bg-sky-50 rounded-lg px-3 py-2 flex items-center gap-2">
                    <Truck className="w-4 h-4" />
                    退货物流：{ticket.returnShipment.carrier} · {ticket.returnShipment.trackingNo}（登记于{' '}
                    {formatDateTime(ticket.returnShipment.submittedAt)}）
                  </div>
                )}

                {needsReturnShipment && (
                  <div className="rounded-lg border border-sky-200 bg-sky-50/60 p-3 flex flex-wrap items-center gap-2">
                    <span className="text-xs font-medium text-sky-900">请填写退货物流：</span>
                    <input
                      value={form.carrier}
                      onChange={(e) =>
                        setShippingForm((prev) => ({
                          ...prev,
                          [ticket.aftersaleNo]: { ...form, carrier: e.target.value },
                        }))
                      }
                      placeholder="快递公司（如 SF）"
                      className="rounded border border-slate-200 bg-white px-2.5 py-1 text-xs w-28"
                    />
                    <input
                      value={form.trackingNo}
                      onChange={(e) =>
                        setShippingForm((prev) => ({
                          ...prev,
                          [ticket.aftersaleNo]: { ...form, trackingNo: e.target.value },
                        }))
                      }
                      placeholder="退货运单号"
                      className="rounded border border-slate-200 bg-white px-2.5 py-1 text-xs flex-1 min-w-40"
                    />
                    <button
                      type="button"
                      disabled={!form.carrier.trim() || !form.trackingNo.trim() || returnShipmentMutation.isPending}
                      onClick={() =>
                        returnShipmentMutation.mutate({
                          aftersaleNo: ticket.aftersaleNo,
                          carrier: form.carrier.trim(),
                          trackingNo: form.trackingNo.trim(),
                        })
                      }
                      className="rounded bg-sky-600 hover:bg-sky-500 disabled:opacity-40 px-3 py-1 text-xs font-semibold text-white cursor-pointer"
                    >
                      提交退货单号
                    </button>
                  </div>
                )}
              </div>
            )
          })}
        </div>
      )}
    </div>
  )
}
