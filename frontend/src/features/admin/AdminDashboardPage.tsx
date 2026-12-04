import { useQuery } from '@tanstack/react-query'
import { catalogApi, orderApi } from '../../shared/api/endpoints'
import { formatDateTime, formatFen } from '../../shared/utils/format'

export function AdminDashboardPage() {
  const productsQuery = useQuery({
    queryKey: ['admin', 'products'],
    queryFn: () => catalogApi.listAdminProducts(),
  })

  const ordersQuery = useQuery({
    queryKey: ['admin', 'orders'],
    queryFn: () => orderApi.listAdminOrders(undefined, 0, 20),
  })

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold text-slate-900">运营管理台概览</h1>
        <p className="text-sm text-slate-500 mt-1">
          已联通 <code>/api/v1/admin/products</code> 与 <code>/api/v1/admin/orders</code>
        </p>
      </div>

      <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
        <div className="rounded-xl border border-slate-200 bg-white p-5">
          <div className="text-xs font-medium text-slate-500">商品总数（当前页）</div>
          <div className="text-2xl font-bold text-slate-900 mt-1">{productsQuery.data?.length ?? '—'}</div>
        </div>
        <div className="rounded-xl border border-slate-200 bg-white p-5">
          <div className="text-xs font-medium text-slate-500">最近订单数</div>
          <div className="text-2xl font-bold text-slate-900 mt-1">{ordersQuery.data?.length ?? '—'}</div>
        </div>
        <div className="rounded-xl border border-slate-200 bg-white p-5">
          <div className="text-xs font-medium text-slate-500">待发货订单</div>
          <div className="text-2xl font-bold text-indigo-700 mt-1">
            {ordersQuery.data?.filter((o) => o.status === 'PAID').length ?? '—'}
          </div>
        </div>
      </div>

      <div className="rounded-xl border border-slate-200 bg-white overflow-hidden">
        <div className="px-5 py-3 border-b border-slate-200 font-semibold text-sm text-slate-800">
          最近订单
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-sm text-left">
            <thead className="bg-slate-50 text-slate-500 text-xs uppercase">
              <tr>
                <th className="px-5 py-2.5">订单号</th>
                <th className="px-5 py-2.5">状态</th>
                <th className="px-5 py-2.5">实付金额</th>
                <th className="px-5 py-2.5">创建时间</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {(ordersQuery.data ?? []).slice(0, 10).map((order) => (
                <tr key={order.orderNo}>
                  <td className="px-5 py-2.5 font-mono text-xs">{order.orderNo}</td>
                  <td className="px-5 py-2.5">{order.status}</td>
                  <td className="px-5 py-2.5 font-medium">{formatFen(order.payAmount, order.currency)}</td>
                  <td className="px-5 py-2.5 text-slate-500">{formatDateTime(order.createdAt)}</td>
                </tr>
              ))}
              {ordersQuery.data && ordersQuery.data.length === 0 && (
                <tr>
                  <td colSpan={4} className="px-5 py-6 text-center text-slate-400">
                    暂无订单数据
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  )
}
