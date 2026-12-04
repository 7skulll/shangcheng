import { useMemo } from 'react'
import { useQuery } from '@tanstack/react-query'
import {
  ArrowRight,
  Box,
  CircleDollarSign,
  Package,
  RefreshCw,
  Truck,
} from 'lucide-react'
import { Link } from 'react-router-dom'
import { catalogApi, orderApi } from '../../shared/api/endpoints'
import { StatusBadge } from '../../shared/components/StatusBadge'
import { Skeleton } from '../../shared/components/ui/Skeleton'
import { formatDateTime, formatFen } from '../../shared/utils/format'

const ORDER_DIST_META = [
  { key: 'PENDING_PAYMENT', label: '待支付', bar: 'bg-amber-400', dot: 'bg-amber-400' },
  { key: 'PAID', label: '待发货', bar: 'bg-indigo-500', dot: 'bg-indigo-500' },
  { key: 'SHIPPED', label: '已发货', bar: 'bg-sky-500', dot: 'bg-sky-500' },
  { key: 'COMPLETED', label: '已完成', bar: 'bg-emerald-500', dot: 'bg-emerald-500' },
  { key: 'CLOSED', label: '已关闭', bar: 'bg-slate-300', dot: 'bg-slate-300' },
]

export function AdminDashboardPage() {
  const productsQuery = useQuery({
    queryKey: ['admin', 'products'],
    queryFn: () => catalogApi.listAdminProducts(),
  })

  const ordersQuery = useQuery({
    queryKey: ['admin', 'orders'],
    queryFn: () => orderApi.listAdminOrders(undefined, 0, 50),
  })

  const products = productsQuery.data ?? []
  const orders = ordersQuery.data ?? []

  const metrics = useMemo(() => {
    const onSaleCount = products.filter((p) => p.status === 'ON_SALE').length
    const pendingShipCount = orders.filter((o) => o.status === 'PAID').length
    const paidGmvFen = orders
      .filter((o) => o.status === 'PAID' || o.status === 'SHIPPED' || o.status === 'COMPLETED')
      .reduce((sum, o) => sum + o.payAmount, 0)

    const counts: Record<string, number> = {}
    for (const o of orders) {
      counts[o.status] = (counts[o.status] ?? 0) + 1
    }

    return { onSaleCount, pendingShipCount, paidGmvFen, counts }
  }, [products, orders])

  const loading = productsQuery.isLoading || ordersQuery.isLoading

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-slate-900">控制台概览</h1>
          <p className="text-sm text-slate-500 mt-1">实时掌握商品上架、订单履约与近期成交核心指标</p>
        </div>
        <button
          type="button"
          onClick={() => {
            productsQuery.refetch()
            ordersQuery.refetch()
          }}
          className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200 bg-white px-3.5 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50 cursor-pointer shadow-2xs"
        >
          <RefreshCw
            className={`w-3.5 h-3.5 ${productsQuery.isFetching || ordersQuery.isFetching ? 'animate-spin' : ''}`}
          />
          刷新数据
        </button>
      </div>

      {/* KPI Cards */}
      <div className="grid grid-cols-1 sm:grid-cols-2 xl:grid-cols-4 gap-4">
        <div className="rounded-2xl border border-slate-200/80 bg-white p-5 shadow-2xs">
          <div className="flex items-center justify-between">
            <span className="text-xs font-medium text-slate-500">在售 / 商品总数</span>
            <div className="w-8 h-8 rounded-xl bg-sky-50 text-sky-600 flex items-center justify-center">
              <Box className="w-4 h-4" />
            </div>
          </div>
          {loading ? (
            <Skeleton className="h-8 w-24 mt-3" />
          ) : (
            <div className="mt-3 flex items-baseline gap-1.5 tabular-nums">
              <span className="text-2xl font-bold text-slate-900">{metrics.onSaleCount}</span>
              <span className="text-sm text-slate-400">/ {products.length}</span>
            </div>
          )}
        </div>

        <div className="rounded-2xl border border-slate-200/80 bg-white p-5 shadow-2xs">
          <div className="flex items-center justify-between">
            <span className="text-xs font-medium text-slate-500">近期订单总量</span>
            <div className="w-8 h-8 rounded-xl bg-slate-100 text-slate-700 flex items-center justify-center">
              <Package className="w-4 h-4" />
            </div>
          </div>
          {loading ? (
            <Skeleton className="h-8 w-20 mt-3" />
          ) : (
            <div className="text-2xl font-bold text-slate-900 mt-3 tabular-nums">{orders.length}</div>
          )}
        </div>

        <div className="rounded-2xl border border-indigo-200/80 bg-indigo-50/40 p-5 shadow-2xs">
          <div className="flex items-center justify-between">
            <span className="text-xs font-medium text-indigo-700">待发货订单</span>
            <div className="w-8 h-8 rounded-xl bg-indigo-100 text-indigo-600 flex items-center justify-center">
              <Truck className="w-4 h-4" />
            </div>
          </div>
          {loading ? (
            <Skeleton className="h-8 w-16 mt-3" />
          ) : (
            <div className="mt-3 flex items-center justify-between">
              <span className="text-2xl font-bold text-indigo-700 tabular-nums">
                {metrics.pendingShipCount}
              </span>
              <Link
                to="/admin/orders"
                className="text-xs font-semibold text-indigo-600 hover:underline inline-flex items-center gap-0.5"
              >
                去发货
                <ArrowRight className="w-3 h-3" />
              </Link>
            </div>
          )}
        </div>

        <div className="rounded-2xl border border-slate-200/80 bg-white p-5 shadow-2xs">
          <div className="flex items-center justify-between">
            <span className="text-xs font-medium text-slate-500">已支付实付额</span>
            <div className="w-8 h-8 rounded-xl bg-emerald-50 text-emerald-600 flex items-center justify-center">
              <CircleDollarSign className="w-4 h-4" />
            </div>
          </div>
          {loading ? (
            <Skeleton className="h-8 w-28 mt-3" />
          ) : (
            <div className="text-2xl font-bold text-emerald-700 mt-3 tabular-nums">
              {formatFen(metrics.paidGmvFen)}
            </div>
          )}
        </div>
      </div>

      {/* Order Status Distribution */}
      <section className="rounded-2xl border border-slate-200/80 bg-white p-5 shadow-2xs space-y-3.5">
        <div className="flex items-center justify-between">
          <h2 className="text-sm font-semibold text-slate-800">订单状态分布</h2>
          <span className="text-xs text-slate-400 tabular-nums">统计最近 {orders.length} 笔订单</span>
        </div>

        <div className="h-2.5 w-full rounded-full bg-slate-100 overflow-hidden flex">
          {orders.length > 0 &&
            ORDER_DIST_META.map((item) => {
              const count = metrics.counts[item.key] ?? 0
              if (count === 0) return null
              const pct = (count / orders.length) * 100
              return (
                <div
                  key={item.key}
                  style={{ width: `${pct}%` }}
                  className={`${item.bar} h-full transition-all`}
                  title={`${item.label}: ${count}`}
                />
              )
            })}
        </div>

        <div className="flex flex-wrap items-center gap-x-5 gap-y-2 text-xs text-slate-600">
          {ORDER_DIST_META.map((item) => (
            <div key={item.key} className="inline-flex items-center gap-1.5 tabular-nums">
              <span className={`w-2 h-2 rounded-full ${item.dot}`} />
              <span>{item.label}</span>
              <strong className="text-slate-900">{metrics.counts[item.key] ?? 0}</strong>
            </div>
          ))}
        </div>
      </section>

      {/* Recent Orders Table */}
      <section className="rounded-2xl border border-slate-200/80 bg-white overflow-hidden shadow-2xs">
        <div className="px-5 py-4 border-b border-slate-200/80 flex items-center justify-between">
          <h2 className="font-semibold text-sm text-slate-900">最近订单</h2>
          <Link
            to="/admin/orders"
            className="text-xs font-medium text-indigo-600 hover:underline inline-flex items-center gap-1"
          >
            管理全部订单
            <ArrowRight className="w-3.5 h-3.5" />
          </Link>
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-sm text-left">
            <thead className="bg-slate-50/80 text-slate-500 text-xs">
              <tr>
                <th className="px-5 py-3 font-semibold">订单号</th>
                <th className="px-5 py-3 font-semibold">买家</th>
                <th className="px-5 py-3 font-semibold">状态</th>
                <th className="px-5 py-3 font-semibold text-right">实付金额</th>
                <th className="px-5 py-3 font-semibold text-right">创建时间</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {orders.slice(0, 10).map((order) => (
                <tr key={order.orderNo} className="hover:bg-slate-50/70 transition">
                  <td className="px-5 py-3 font-mono text-xs font-medium text-slate-800">
                    {order.orderNo}
                  </td>
                  <td className="px-5 py-3 text-xs text-slate-500 tabular-nums">#{order.userId}</td>
                  <td className="px-5 py-3">
                    <div className="flex items-center gap-1.5">
                      <StatusBadge status={order.status} />
                      {order.refundStatus !== 'NONE' && <StatusBadge status={order.refundStatus} />}
                    </div>
                  </td>
                  <td className="px-5 py-3 font-semibold text-slate-900 text-right tabular-nums">
                    {formatFen(order.payAmount, order.currency)}
                  </td>
                  <td className="px-5 py-3 text-slate-500 text-xs text-right tabular-nums">
                    {formatDateTime(order.createdAt)}
                  </td>
                </tr>
              ))}
              {!ordersQuery.isLoading && orders.length === 0 && (
                <tr>
                  <td colSpan={5} className="px-5 py-10 text-center text-slate-400 text-sm">
                    暂无订单数据
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      </section>
    </div>
  )
}
