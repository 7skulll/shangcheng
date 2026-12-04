import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { AlertTriangle, MapPin, RefreshCw, Truck } from 'lucide-react'
import { orderApi } from '../../shared/api/endpoints'
import { StatusBadge } from '../../shared/components/StatusBadge'
import { ListCardSkeleton } from '../../shared/components/ui/Skeleton'
import { toast } from '../../shared/store/toastStore'
import { formatDateTime, formatFen } from '../../shared/utils/format'

const STATUS_TABS = [
  { key: '', label: '全部订单' },
  { key: 'PAID', label: '待发货' },
  { key: 'PENDING_PAYMENT', label: '待支付' },
  { key: 'SHIPPED', label: '已发货' },
  { key: 'COMPLETED', label: '已完成' },
  { key: 'CLOSED', label: '已关闭' },
]

export function AdminOrdersPage() {
  const queryClient = useQueryClient()
  const [statusFilter, setStatusFilter] = useState('PAID')
  const [shipForms, setShipForms] = useState<Record<string, { carrier: string; trackingNo: string }>>({})

  const ordersQuery = useQuery({
    queryKey: ['admin', 'orders', statusFilter],
    queryFn: () => orderApi.listAdminOrders(statusFilter || undefined, 0, 50),
  })

  const shipMutation = useMutation({
    mutationFn: ({ orderNo, carrier, trackingNo }: { orderNo: string; carrier: string; trackingNo: string }) =>
      orderApi.shipOrder(orderNo, carrier, trackingNo),
    onSuccess: (res) => {
      queryClient.invalidateQueries({ queryKey: ['admin', 'orders'] })
      toast.success(`订单 ${res.orderNo} 已发货（${res.carrier} ${res.trackingNo}）`)
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '发货失败'),
  })

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-slate-900">订单履约与发货台</h1>
          <p className="text-sm text-slate-500 mt-1">按状态筛选订单，为已支付且含地址快照的订单登记物流发货</p>
        </div>
        <button
          type="button"
          onClick={() => ordersQuery.refetch()}
          className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200 bg-white px-3.5 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50 cursor-pointer"
        >
          <RefreshCw className={`w-3.5 h-3.5 ${ordersQuery.isFetching ? 'animate-spin' : ''}`} />
          刷新
        </button>
      </div>

      {/* Status Filter Tabs */}
      <div className="flex flex-wrap gap-2">
        {STATUS_TABS.map((tab) => (
          <button
            key={tab.key || 'ALL'}
            type="button"
            onClick={() => setStatusFilter(tab.key)}
            className={`rounded-full px-4 py-1.5 text-xs font-medium cursor-pointer transition ${
              statusFilter === tab.key
                ? 'bg-indigo-600 text-white shadow-2xs'
                : 'bg-white border border-slate-200 text-slate-600 hover:bg-slate-50'
            }`}
          >
            {tab.label}
          </button>
        ))}
      </div>

      {ordersQuery.isLoading ? (
        <ListCardSkeleton rows={3} />
      ) : (
        <div className="space-y-3.5">
          {(ordersQuery.data ?? []).map((order) => {
            const form = shipForms[order.orderNo] ?? {
              carrier: 'SF',
              trackingNo: `SF${order.orderNo.slice(-8)}`,
            }
            const canShip =
              order.status === 'PAID' && order.refundStatus === 'NONE' && !order.activeAftersaleNo

            return (
              <article
                key={order.orderNo}
                className="rounded-2xl border border-slate-200/80 bg-white p-5 shadow-2xs space-y-4"
              >
                <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-100 pb-3">
                  <div className="flex flex-wrap items-center gap-2.5 text-sm">
                    <span className="font-mono text-xs font-semibold text-slate-900">
                      {order.orderNo}
                    </span>
                    <span className="rounded-md bg-slate-100 px-2 py-0.5 text-[11px] font-medium text-slate-600 tabular-nums">
                      买家 #{order.userId}
                    </span>
                    <span className="text-xs text-slate-400 tabular-nums">
                      {formatDateTime(order.createdAt)}
                    </span>
                  </div>
                  <div className="flex items-center gap-1.5">
                    <StatusBadge status={order.status} />
                    {order.refundStatus !== 'NONE' && <StatusBadge status={order.refundStatus} />}
                  </div>
                </div>

                <div className="flex flex-wrap items-center justify-between gap-3 text-sm">
                  {order.address ? (
                    <div className="flex items-start gap-2 text-slate-600 min-w-0">
                      <MapPin className="w-4 h-4 text-slate-400 shrink-0 mt-0.5" />
                      <div className="text-xs sm:text-sm leading-relaxed">
                        <span className="font-medium text-slate-900">{order.address.receiverName}</span>{' '}
                        <span className="text-slate-500 tabular-nums">({order.address.receiverPhone})</span>
                        <span className="mx-1.5 text-slate-300">·</span>
                        <span>{order.address.receiverAddress}</span>
                      </div>
                    </div>
                  ) : (
                    <div className="inline-flex items-center gap-1.5 rounded-lg bg-amber-50 border border-amber-200/80 px-3 py-1.5 text-xs text-amber-800">
                      <AlertTriangle className="w-3.5 h-3.5 shrink-0" />
                      未填写收货地址（发货需订单带地址快照）
                    </div>
                  )}

                  <div className="text-right shrink-0">
                    <div className="text-[11px] text-slate-400">实付金额</div>
                    <div className="text-base font-bold text-indigo-700 tabular-nums">
                      {formatFen(order.payAmount, order.currency)}
                    </div>
                  </div>
                </div>

                {canShip && (
                  <div className="rounded-xl border border-indigo-200/80 bg-indigo-50/50 p-3.5 flex flex-wrap items-center gap-2.5">
                    <span className="inline-flex items-center gap-1.5 text-xs font-semibold text-indigo-900">
                      <Truck className="w-4 h-4 text-indigo-600" />
                      登记发货
                    </span>
                    <input
                      value={form.carrier}
                      onChange={(e) =>
                        setShipForms((prev) => ({
                          ...prev,
                          [order.orderNo]: { ...form, carrier: e.target.value },
                        }))
                      }
                      placeholder="承运商（如 SF）"
                      className="rounded-lg border border-slate-200 bg-white px-3 py-1.5 text-xs w-28 focus:outline-none focus:border-indigo-500"
                    />
                    <input
                      value={form.trackingNo}
                      onChange={(e) =>
                        setShipForms((prev) => ({
                          ...prev,
                          [order.orderNo]: { ...form, trackingNo: e.target.value },
                        }))
                      }
                      placeholder="快递单号"
                      className="rounded-lg border border-slate-200 bg-white px-3 py-1.5 text-xs flex-1 min-w-44 font-mono focus:outline-none focus:border-indigo-500"
                    />
                    <button
                      type="button"
                      disabled={shipMutation.isPending || !order.address}
                      onClick={() =>
                        shipMutation.mutate({
                          orderNo: order.orderNo,
                          carrier: form.carrier.trim(),
                          trackingNo: form.trackingNo.trim(),
                        })
                      }
                      className="rounded-lg bg-indigo-600 hover:bg-indigo-500 disabled:opacity-40 px-4 py-1.5 text-xs font-semibold text-white cursor-pointer"
                    >
                      确认发货
                    </button>
                  </div>
                )}
              </article>
            )
          })}

          {ordersQuery.data && ordersQuery.data.length === 0 && (
            <div className="rounded-2xl border border-slate-200 bg-white p-10 text-center text-sm text-slate-400">
              当前状态下暂无订单
            </div>
          )}
        </div>
      )}
    </div>
  )
}
