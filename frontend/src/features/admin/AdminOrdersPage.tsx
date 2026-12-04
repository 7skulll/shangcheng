import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { RefreshCw, Truck } from 'lucide-react'
import { orderApi } from '../../shared/api/endpoints'
import { StatusBadge } from '../../shared/components/StatusBadge'
import { formatDateTime, formatFen } from '../../shared/utils/format'

const STATUS_OPTIONS = ['', 'PAID', 'PENDING_PAYMENT', 'SHIPPED', 'COMPLETED', 'CLOSED']

export function AdminOrdersPage() {
  const queryClient = useQueryClient()
  const [statusFilter, setStatusFilter] = useState('PAID')
  const [shipForms, setShipForms] = useState<Record<string, { carrier: string; trackingNo: string }>>({})
  const [notice, setNotice] = useState<{ type: 'ok' | 'err'; text: string } | null>(null)

  const ordersQuery = useQuery({
    queryKey: ['admin', 'orders', statusFilter],
    queryFn: () => orderApi.listAdminOrders(statusFilter || undefined, 0, 50),
  })

  const shipMutation = useMutation({
    mutationFn: ({ orderNo, carrier, trackingNo }: { orderNo: string; carrier: string; trackingNo: string }) =>
      orderApi.shipOrder(orderNo, carrier, trackingNo),
    onSuccess: (res) => {
      queryClient.invalidateQueries({ queryKey: ['admin', 'orders'] })
      setNotice({ type: 'ok', text: `订单 ${res.orderNo} 已发货（${res.carrier} ${res.trackingNo}）` })
    },
    onError: (err) => setNotice({ type: 'err', text: err instanceof Error ? err.message : '发货失败' }),
  })

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-2xl font-bold text-slate-900">订单履约与发货台</h1>
        <button
          type="button"
          onClick={() => ordersQuery.refetch()}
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

      <div className="flex flex-wrap gap-2">
        {STATUS_OPTIONS.map((st) => (
          <button
            key={st || 'ALL'}
            type="button"
            onClick={() => setStatusFilter(st)}
            className={`rounded-full px-3.5 py-1 text-xs font-medium cursor-pointer ${
              statusFilter === st
                ? 'bg-indigo-600 text-white'
                : 'bg-white border border-slate-200 text-slate-600 hover:bg-slate-50'
            }`}
          >
            {st || '全部'}
          </button>
        ))}
      </div>

      <div className="space-y-3">
        {(ordersQuery.data ?? []).map((order) => {
          const form = shipForms[order.orderNo] ?? {
            carrier: 'SF',
            trackingNo: `SF${order.orderNo.slice(-8)}`,
          }
          const canShip = order.status === 'PAID' && order.refundStatus === 'NONE' && !order.activeAftersaleNo
          return (
            <div key={order.orderNo} className="rounded-xl border border-slate-200 bg-white p-5 space-y-3">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="flex items-center gap-2 text-sm">
                  <span className="font-mono text-xs font-semibold text-slate-800">{order.orderNo}</span>
                  <span className="text-xs text-slate-400">买家 #{order.userId}</span>
                  <span className="text-xs text-slate-400">{formatDateTime(order.createdAt)}</span>
                </div>
                <div className="flex items-center gap-2">
                  <StatusBadge status={order.status} />
                  {order.refundStatus !== 'NONE' && <StatusBadge status={order.refundStatus} />}
                </div>
              </div>

              <div className="text-sm text-slate-600 flex flex-wrap justify-between gap-2">
                <div>
                  {order.address
                    ? `收件人：${order.address.receiverName} (${order.address.receiverPhone}) · ${order.address.receiverAddress}`
                    : '未填写收货地址（发货需带地址快照）'}
                </div>
                <div className="font-semibold text-sky-700">{formatFen(order.payAmount, order.currency)}</div>
              </div>

              {canShip && (
                <div className="rounded-lg border border-indigo-200 bg-indigo-50/50 p-3 flex flex-wrap items-center gap-2">
                  <Truck className="w-4 h-4 text-indigo-600" />
                  <input
                    value={form.carrier}
                    onChange={(e) =>
                      setShipForms((prev) => ({
                        ...prev,
                        [order.orderNo]: { ...form, carrier: e.target.value },
                      }))
                    }
                    placeholder="承运商"
                    className="rounded border border-slate-200 bg-white px-2.5 py-1 text-xs w-24"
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
                    className="rounded border border-slate-200 bg-white px-2.5 py-1 text-xs flex-1 min-w-40"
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
                    className="rounded bg-indigo-600 hover:bg-indigo-500 disabled:opacity-40 px-3 py-1 text-xs font-semibold text-white cursor-pointer"
                  >
                    确认发货
                  </button>
                </div>
              )}
            </div>
          )
        })}
        {ordersQuery.data && ordersQuery.data.length === 0 && (
          <div className="rounded-xl border border-slate-200 bg-white p-8 text-center text-sm text-slate-400">
            当前状态下暂无订单
          </div>
        )}
      </div>
    </div>
  )
}
