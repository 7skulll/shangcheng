import { useQuery } from '@tanstack/react-query'
import { Coins, RefreshCw } from 'lucide-react'
import { pointsApi } from '../../shared/api/endpoints'
import { BuyerAuthRequired } from '../../shared/components/BuyerAuthRequired'
import { useAuthStore } from '../../shared/store/authStore'
import { formatDateTime } from '../../shared/utils/format'

export function PointsPage() {
  const session = useAuthStore((s) => s.session)

  const accountQuery = useQuery({
    queryKey: ['points', 'account'],
    queryFn: () => pointsApi.getAccount(),
    enabled: Boolean(session),
  })

  const ledgerQuery = useQuery({
    queryKey: ['points', 'ledger'],
    queryFn: () => pointsApi.getLedger(),
    enabled: Boolean(session),
  })

  if (!session) {
    return <BuyerAuthRequired title="查看我的积分需要登录买家身份" />
  }

  const acc = accountQuery.data

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-2xl font-bold text-slate-900">我的积分</h1>
          <p className="text-sm text-slate-500 mt-1">
            订单支付后由 RocketMQ 异步消费自动发放积分，退款后自动扣减回退
          </p>
        </div>
        <button
          type="button"
          onClick={() => {
            accountQuery.refetch()
            ledgerQuery.refetch()
          }}
          className="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 bg-white px-3 py-1.5 text-sm font-medium text-slate-700 hover:bg-slate-50 cursor-pointer"
        >
          <RefreshCw className="w-4 h-4" />
          刷新
        </button>
      </div>

      <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
        <div className="rounded-xl border border-amber-200 bg-amber-50/70 p-5">
          <div className="flex items-center gap-1.5 text-xs font-medium text-amber-800">
            <Coins className="w-4 h-4" />
            当前可用积分
          </div>
          <div className="text-3xl font-bold text-amber-900 mt-2">{acc?.balance ?? 0}</div>
        </div>
        <div className="rounded-xl border border-slate-200 bg-white p-5">
          <div className="text-xs font-medium text-slate-500">累计获取</div>
          <div className="text-2xl font-bold text-emerald-700 mt-2">+{acc?.totalEarned ?? 0}</div>
        </div>
        <div className="rounded-xl border border-slate-200 bg-white p-5">
          <div className="text-xs font-medium text-slate-500">累计扣减</div>
          <div className="text-2xl font-bold text-rose-600 mt-2">-{acc?.totalDeducted ?? 0}</div>
        </div>
      </div>

      <div className="rounded-xl border border-slate-200 bg-white overflow-hidden">
        <div className="px-5 py-3 border-b border-slate-200 font-semibold text-sm text-slate-800">
          积分流水记录
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-sm text-left">
            <thead className="bg-slate-50 text-slate-500 text-xs uppercase">
              <tr>
                <th className="px-5 py-2.5">变动类型</th>
                <th className="px-5 py-2.5">订单号</th>
                <th className="px-5 py-2.5">积分变动</th>
                <th className="px-5 py-2.5">变动后余额</th>
                <th className="px-5 py-2.5">时间</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {(ledgerQuery.data ?? []).map((row) => (
                <tr key={row.id}>
                  <td className="px-5 py-2.5 font-medium text-slate-800">{row.changeType}</td>
                  <td className="px-5 py-2.5 font-mono text-xs text-slate-600">{row.orderNo}</td>
                  <td
                    className={`px-5 py-2.5 font-semibold ${
                      row.pointsDelta >= 0 ? 'text-emerald-600' : 'text-rose-600'
                    }`}
                  >
                    {row.pointsDelta >= 0 ? `+${row.pointsDelta}` : row.pointsDelta}
                  </td>
                  <td className="px-5 py-2.5 text-slate-700">{row.balanceAfter}</td>
                  <td className="px-5 py-2.5 text-slate-500 text-xs">{formatDateTime(row.createdAt)}</td>
                </tr>
              ))}
              {ledgerQuery.data && ledgerQuery.data.length === 0 && (
                <tr>
                  <td colSpan={5} className="px-5 py-8 text-center text-slate-400">
                    暂无积分变动记录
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
