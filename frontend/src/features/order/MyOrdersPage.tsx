import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { ArrowRight, CreditCard, RefreshCw } from 'lucide-react'
import { Link } from 'react-router-dom'
import { orderApi } from '../../shared/api/endpoints'
import { BuyerAuthRequired } from '../../shared/components/BuyerAuthRequired'
import { StatusBadge } from '../../shared/components/StatusBadge'
import { useAuthStore } from '../../shared/store/authStore'
import { formatDateTime, formatFen } from '../../shared/utils/format'

const STATUS_TABS = [
  { key: '', label: '全部' },
  { key: 'PENDING_PAYMENT', label: '待支付' },
  { key: 'PAID', label: '待发货' },
  { key: 'SHIPPED', label: '已发货' },
  { key: 'COMPLETED', label: '已完成' },
  { key: 'CLOSED', label: '已关闭' },
]

export function MyOrdersPage() {
  const session = useAuthStore((s) => s.session)
  const [statusFilter, setStatusFilter] = useState('')

  const ordersQuery = useQuery({
    queryKey: ['orders', 'my', statusFilter],
    queryFn: () => orderApi.listMyOrders(statusFilter || undefined, 0, 50),
    enabled: Boolean(session),
  })

  if (!session) {
    return <BuyerAuthRequired title="查看我的订单需要登录买家身份" />
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-2xl font-bold text-slate-900">我的订单</h1>
        <button
          type="button"
          onClick={() => ordersQuery.refetch()}
          className="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 bg-white px-3 py-1.5 text-sm font-medium text-slate-700 hover:bg-slate-50 cursor-pointer"
        >
          <RefreshCw className="w-4 h-4" />
          刷新
        </button>
      </div>

      <div className="flex flex-wrap gap-2">
        {STATUS_TABS.map((tab) => (
          <button
            key={tab.key}
            type="button"
            onClick={() => setStatusFilter(tab.key)}
            className={`rounded-full px-4 py-1.5 text-sm font-medium transition cursor-pointer ${
              statusFilter === tab.key
                ? 'bg-sky-600 text-white'
                : 'bg-white border border-slate-200 text-slate-600 hover:bg-slate-50'
            }`}
          >
            {tab.label}
          </button>
        ))}
      </div>

      {ordersQuery.isLoading && (
        <div className="rounded-xl border border-slate-200 bg-white p-8 text-sm text-slate-500">加载订单中...</div>
      )}

      {ordersQuery.data && ordersQuery.data.length === 0 && (
        <div className="rounded-xl border border-slate-200 bg-white p-8 text-center text-sm text-slate-500">
          当前筛选下暂无订单。
        </div>
      )}

      <div className="space-y-4">
        {(ordersQuery.data ?? []).map((order) => (
          <div key={order.orderNo} className="rounded-xl border border-slate-200 bg-white p-5 space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-100 pb-3">
              <div className="flex items-center gap-3 text-sm">
                <span className="font-mono text-xs text-slate-600">{order.orderNo}</span>
                <span className="text-xs text-slate-400">{formatDateTime(order.createdAt)}</span>
              </div>
              <div className="flex items-center gap-2">
                <StatusBadge status={order.status} />
                {order.refundStatus !== 'NONE' && <StatusBadge status={order.refundStatus} />}
              </div>
            </div>

            <div className="space-y-2">
              {order.items.map((item) => (
                <div key={item.skuId} className="flex items-center justify-between text-sm">
                  <div>
                    <span className="font-medium text-slate-900">{item.productName}</span>
                    <span className="text-slate-500 ml-2">{item.skuName}</span>
                    <span className="text-xs text-slate-400 ml-2">× {item.quantity}</span>
                  </div>
                  <div className="text-slate-700">{formatFen(item.lineAmount, order.currency)}</div>
                </div>
              ))}
            </div>

            <div className="flex flex-wrap items-center justify-between gap-3 border-t border-slate-100 pt-3">
              <div className="text-sm text-slate-600">
                实付：<strong className="text-lg text-sky-700">{formatFen(order.payAmount, order.currency)}</strong>
                {order.discountAmount > 0 && (
                  <span className="text-xs text-emerald-600 ml-2">已优惠 {formatFen(order.discountAmount)}</span>
                )}
              </div>
              <div className="flex items-center gap-2">
                {order.status === 'PENDING_PAYMENT' && (
                  <Link
                    to={`/shop/pay/${order.orderNo}`}
                    className="inline-flex items-center gap-1.5 rounded-lg bg-sky-600 hover:bg-sky-500 px-3.5 py-1.5 text-xs font-semibold text-white"
                  >
                    <CreditCard className="w-3.5 h-3.5" />
                    去支付
                  </Link>
                )}
                <Link
                  to={`/shop/orders/${order.orderNo}`}
                  className="inline-flex items-center gap-1 rounded-lg border border-slate-200 px-3.5 py-1.5 text-xs font-medium text-slate-700 hover:bg-slate-50"
                >
                  订单详情
                  <ArrowRight className="w-3.5 h-3.5" />
                </Link>
              </div>
            </div>
          </div>
        ))}
      </div>
    </div>
  )
}
