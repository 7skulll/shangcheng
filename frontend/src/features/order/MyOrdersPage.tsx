import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { ArrowRight, CreditCard, Package, RefreshCw } from 'lucide-react'
import { Link } from 'react-router-dom'
import { orderApi } from '../../shared/api/endpoints'
import { BuyerAuthRequired } from '../../shared/components/BuyerAuthRequired'
import { StatusBadge } from '../../shared/components/StatusBadge'
import { EmptyState } from '../../shared/components/ui/EmptyState'
import { ProductVisual } from '../../shared/components/ui/ProductVisual'
import { ListCardSkeleton } from '../../shared/components/ui/Skeleton'
import { useAuthStore } from '../../shared/store/authStore'
import { formatDateTime, formatFen } from '../../shared/utils/format'

const STATUS_TABS = [
  { key: '', label: '全部订单' },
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
        <div>
          <h1 className="text-2xl font-bold text-ink">我的订单</h1>
          <p className="text-sm text-ink-secondary mt-1">查看支付进度、物流状态、确认收货与售后服务</p>
        </div>
        <button
          type="button"
          onClick={() => ordersQuery.refetch()}
          className="inline-flex items-center gap-1.5 rounded-full border border-border-warm bg-surface px-4 py-2 text-sm font-medium text-ink-secondary hover:text-ink cursor-pointer"
        >
          <RefreshCw className={`w-3.5 h-3.5 ${ordersQuery.isFetching ? 'animate-spin' : ''}`} />
          刷新
        </button>
      </div>

      {/* Status Filter Tabs */}
      <div className="flex flex-wrap gap-2">
        {STATUS_TABS.map((tab) => (
          <button
            key={tab.key}
            type="button"
            onClick={() => setStatusFilter(tab.key)}
            className={`rounded-full px-4 py-1.5 text-sm font-medium transition cursor-pointer ${
              statusFilter === tab.key
                ? 'bg-brand text-white shadow-xs'
                : 'bg-surface border border-border-warm text-ink-secondary hover:border-stone-300 hover:text-ink'
            }`}
          >
            {tab.label}
          </button>
        ))}
      </div>

      {ordersQuery.isLoading && <ListCardSkeleton rows={3} />}

      {!ordersQuery.isLoading && ordersQuery.data && ordersQuery.data.length === 0 && (
        <EmptyState
          icon={<Package className="w-6 h-6" />}
          title="当前筛选下暂无订单"
          description="去精选首页选购心仪商品，体验完整下单与演示支付流程。"
          actionLabel="去逛精选商品"
          actionTo="/shop"
        />
      )}

      <div className="space-y-4">
        {(ordersQuery.data ?? []).map((order) => (
          <article
            key={order.orderNo}
            className="rounded-3xl border border-border-warm bg-surface p-5 sm:p-6 shadow-card hover:shadow-card-hover transition space-y-4"
          >
            <div className="flex flex-wrap items-center justify-between gap-2 border-b border-border-subtle pb-3.5">
              <div className="flex flex-wrap items-center gap-3 text-sm">
                <span className="font-mono text-xs font-semibold text-ink">{order.orderNo}</span>
                <span className="text-xs text-ink-muted tabular-nums">
                  {formatDateTime(order.createdAt)}
                </span>
              </div>
              <div className="flex items-center gap-2">
                <StatusBadge status={order.status} />
                {order.refundStatus !== 'NONE' && <StatusBadge status={order.refundStatus} />}
              </div>
            </div>

            <div className="space-y-3">
              {order.items.map((item) => (
                <div key={item.skuId} className="flex items-center justify-between gap-3 text-sm">
                  <div className="flex items-center gap-3 min-w-0">
                    <ProductVisual
                      productId={item.skuId}
                      name={item.productName}
                      size="sm"
                      className="w-11 h-11 rounded-xl shrink-0"
                    />
                    <div className="min-w-0">
                      <div className="font-medium text-ink truncate">{item.productName}</div>
                      <div className="text-xs text-ink-secondary mt-0.5">
                        {item.skuName} · × {item.quantity}
                      </div>
                    </div>
                  </div>
                  <div className="font-semibold text-ink tabular-nums shrink-0">
                    {formatFen(item.lineAmount, order.currency)}
                  </div>
                </div>
              ))}
            </div>

            <div className="flex flex-wrap items-center justify-between gap-3 border-t border-border-subtle pt-4">
              <div className="flex flex-wrap items-baseline gap-2 text-sm text-ink-secondary">
                <span>实付</span>
                <strong className="text-xl font-bold text-brand tabular-nums">
                  {formatFen(order.payAmount, order.currency)}
                </strong>
                {order.discountAmount > 0 && (
                  <span className="rounded-full bg-emerald-50 border border-emerald-200/80 px-2 py-0.5 text-[11px] font-medium text-emerald-700 tabular-nums">
                    已省 {formatFen(order.discountAmount)}
                  </span>
                )}
              </div>

              <div className="flex items-center gap-2">
                {order.status === 'PENDING_PAYMENT' && (
                  <Link
                    to={`/shop/pay/${order.orderNo}`}
                    className="inline-flex items-center gap-1.5 rounded-full bg-brand hover:bg-brand-hover px-4 py-2 text-xs font-semibold text-white shadow-xs"
                  >
                    <CreditCard className="w-3.5 h-3.5" />
                    去支付
                  </Link>
                )}
                <Link
                  to={`/shop/orders/${order.orderNo}`}
                  className="inline-flex items-center gap-1 rounded-full border border-border-warm bg-surface hover:bg-surface-muted px-4 py-2 text-xs font-medium text-ink"
                >
                  订单详情
                  <ArrowRight className="w-3.5 h-3.5" />
                </Link>
              </div>
            </div>
          </article>
        ))}
      </div>
    </div>
  )
}
