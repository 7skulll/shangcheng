import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { RefreshCw, RotateCcw, Truck } from 'lucide-react'
import { Link } from 'react-router-dom'
import { aftersaleApi } from '../../shared/api/endpoints'
import { BuyerAuthRequired } from '../../shared/components/BuyerAuthRequired'
import { StatusBadge } from '../../shared/components/StatusBadge'
import { EmptyState } from '../../shared/components/ui/EmptyState'
import { ListCardSkeleton } from '../../shared/components/ui/Skeleton'
import { useAuthStore } from '../../shared/store/authStore'
import { toast } from '../../shared/store/toastStore'
import { formatDateTime, formatFen } from '../../shared/utils/format'

export function AftersalesPage() {
  const session = useAuthStore((s) => s.session)
  const queryClient = useQueryClient()

  const [shippingForm, setShippingForm] = useState<
    Record<string, { carrier: string; trackingNo: string }>
  >({})

  const listQuery = useQuery({
    queryKey: ['aftersales', 'my'],
    queryFn: () => aftersaleApi.listMy(),
    enabled: Boolean(session),
  })

  const returnShipmentMutation = useMutation({
    mutationFn: ({
      aftersaleNo,
      carrier,
      trackingNo,
    }: {
      aftersaleNo: string
      carrier: string
      trackingNo: string
    }) => aftersaleApi.submitReturnShipment(aftersaleNo, carrier, trackingNo),
    onSuccess: (res) => {
      queryClient.invalidateQueries({ queryKey: ['aftersales', 'my'] })
      toast.success(`已登记退货物流（售后单 ${res.aftersaleNo}），等待管理员验收`)
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '登记退货物流失败'),
  })

  if (!session) {
    return <BuyerAuthRequired title="查看售后进度需要登录买家身份" />
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-ink">售后中心</h1>
          <p className="text-sm text-ink-secondary mt-1">
            在「订单详情」发起仅退款或退货退款，审核通过后可在此登记退货物流单号
          </p>
        </div>
        <button
          type="button"
          onClick={() => listQuery.refetch()}
          className="inline-flex items-center gap-1.5 rounded-full border border-border-warm bg-surface px-4 py-2 text-sm font-medium text-ink-secondary hover:text-ink cursor-pointer"
        >
          <RefreshCw className={`w-3.5 h-3.5 ${listQuery.isFetching ? 'animate-spin' : ''}`} />
          刷新
        </button>
      </div>

      {listQuery.isLoading ? (
        <ListCardSkeleton rows={2} />
      ) : (listQuery.data ?? []).length === 0 ? (
        <EmptyState
          icon={<RotateCcw className="w-6 h-6" />}
          title="暂无售后工单"
          description="您可以在「我的订单」中对已支付或已完成的订单发起仅退款或退货退款。"
          actionLabel="前往我的订单"
          actionTo="/shop/orders"
        />
      ) : (
        <div className="space-y-4">
          {listQuery.data?.map((ticket) => {
            const form = shippingForm[ticket.aftersaleNo] ?? { carrier: 'SF', trackingNo: '' }
            const needsReturnShipment = ticket.status === 'RETURN_PENDING' && !ticket.returnShipment
            return (
              <article
                key={ticket.aftersaleNo}
                className="rounded-3xl border border-border-warm bg-surface p-5 sm:p-6 shadow-card space-y-4"
              >
                <div className="flex flex-wrap items-center justify-between gap-2 border-b border-border-subtle pb-3.5">
                  <div className="flex flex-wrap items-center gap-2.5 text-sm">
                    <span className="font-mono text-xs font-semibold text-ink">
                      {ticket.aftersaleNo}
                    </span>
                    <span className="rounded-full bg-surface-muted px-2.5 py-0.5 text-xs font-medium text-ink-secondary">
                      {ticket.type === 'REFUND_ONLY' ? '仅退款' : '退货退款'}
                    </span>
                    <Link
                      to={`/shop/orders/${ticket.orderNo}`}
                      className="text-xs text-brand hover:underline font-mono"
                    >
                      订单 {ticket.orderNo}
                    </Link>
                  </div>
                  <StatusBadge status={ticket.status} />
                </div>

                <div className="grid grid-cols-1 sm:grid-cols-3 gap-3 text-sm">
                  <div className="rounded-2xl bg-surface-muted/60 px-4 py-3">
                    <div className="text-xs text-ink-muted">预计退款金额</div>
                    <div className="text-lg font-bold text-purple-700 tabular-nums mt-0.5">
                      {formatFen(ticket.refundAmount, ticket.currency)}
                    </div>
                  </div>
                  <div className="rounded-2xl bg-surface-muted/60 px-4 py-3">
                    <div className="text-xs text-ink-muted">申请原因</div>
                    <div className="text-sm text-ink mt-1">{ticket.reason || '—'}</div>
                  </div>
                  <div className="rounded-2xl bg-surface-muted/60 px-4 py-3">
                    <div className="text-xs text-ink-muted">申请时间</div>
                    <div className="text-xs text-ink-secondary mt-1.5 tabular-nums">
                      {formatDateTime(ticket.createdAt)}
                    </div>
                  </div>
                </div>

                {ticket.reviewNote && (
                  <div className="text-xs text-ink-secondary bg-surface-muted/70 rounded-xl px-3.5 py-2.5">
                    审核备注：{ticket.reviewNote}
                  </div>
                )}

                {ticket.returnShipment && (
                  <div className="text-xs text-sky-900 bg-sky-50 border border-sky-200/70 rounded-xl px-3.5 py-2.5 flex items-center gap-2">
                    <Truck className="w-4 h-4 text-sky-600 shrink-0" />
                    <span>
                      退货物流：<strong>{ticket.returnShipment.carrier}</strong> ·{' '}
                      <span className="font-mono">{ticket.returnShipment.trackingNo}</span>（登记于{' '}
                      {formatDateTime(ticket.returnShipment.submittedAt)}）
                    </span>
                  </div>
                )}

                {needsReturnShipment && (
                  <div className="rounded-2xl border border-brand-border bg-brand-soft/60 p-4 flex flex-wrap items-center gap-2.5">
                    <span className="text-xs font-semibold text-brand-strong">请填写退货物流：</span>
                    <input
                      value={form.carrier}
                      onChange={(e) =>
                        setShippingForm((prev) => ({
                          ...prev,
                          [ticket.aftersaleNo]: { ...form, carrier: e.target.value },
                        }))
                      }
                      placeholder="快递公司（如 SF）"
                      className="rounded-full border border-border-warm bg-surface px-3.5 py-1.5 text-xs w-32 focus:outline-none focus:border-brand"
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
                      className="rounded-full border border-border-warm bg-surface px-3.5 py-1.5 text-xs flex-1 min-w-44 focus:outline-none focus:border-brand"
                    />
                    <button
                      type="button"
                      disabled={
                        !form.carrier.trim() ||
                        !form.trackingNo.trim() ||
                        returnShipmentMutation.isPending
                      }
                      onClick={() =>
                        returnShipmentMutation.mutate({
                          aftersaleNo: ticket.aftersaleNo,
                          carrier: form.carrier.trim(),
                          trackingNo: form.trackingNo.trim(),
                        })
                      }
                      className="rounded-full bg-brand hover:bg-brand-hover disabled:opacity-40 px-4 py-1.5 text-xs font-semibold text-white cursor-pointer"
                    >
                      提交退货单号
                    </button>
                  </div>
                )}
              </article>
            )
          })}
        </div>
      )}
    </div>
  )
}
