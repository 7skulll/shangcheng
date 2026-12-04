import { useQuery } from '@tanstack/react-query'
import { Coins, RefreshCw, TrendingDown, TrendingUp } from 'lucide-react'
import { Link } from 'react-router-dom'
import { pointsApi } from '../../shared/api/endpoints'
import { BuyerAuthRequired } from '../../shared/components/BuyerAuthRequired'
import { EmptyState } from '../../shared/components/ui/EmptyState'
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
    <div className="space-y-7">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-ink">我的积分</h1>
          <p className="text-sm text-ink-secondary mt-1">
            订单支付后由异步消息自动发放积分，退款完成后自动扣减回退
          </p>
        </div>
        <button
          type="button"
          onClick={() => {
            accountQuery.refetch()
            ledgerQuery.refetch()
          }}
          className="inline-flex items-center gap-1.5 rounded-full border border-border-warm bg-surface px-4 py-2 text-sm font-medium text-ink-secondary hover:text-ink cursor-pointer"
        >
          <RefreshCw
            className={`w-3.5 h-3.5 ${accountQuery.isFetching || ledgerQuery.isFetching ? 'animate-spin' : ''}`}
          />
          刷新
        </button>
      </div>

      {/* Points Asset Cards */}
      <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
        <div className="rounded-3xl bg-gradient-to-br from-[#2B221D] via-[#3F2E22] to-[#6B3E1F] text-white p-6 shadow-card">
          <div className="flex items-center gap-1.5 text-xs font-medium text-amber-200/90">
            <Coins className="w-4 h-4" />
            当前可用积分
          </div>
          <div className="text-4xl font-extrabold tabular-nums mt-2.5">{acc?.balance ?? 0}</div>
        </div>

        <div className="rounded-3xl border border-border-warm bg-surface p-6 shadow-card">
          <div className="flex items-center gap-1.5 text-xs font-medium text-ink-muted">
            <TrendingUp className="w-4 h-4 text-emerald-600" />
            累计获取
          </div>
          <div className="text-3xl font-bold text-emerald-700 tabular-nums mt-2.5">
            +{acc?.totalEarned ?? 0}
          </div>
        </div>

        <div className="rounded-3xl border border-border-warm bg-surface p-6 shadow-card">
          <div className="flex items-center gap-1.5 text-xs font-medium text-ink-muted">
            <TrendingDown className="w-4 h-4 text-rose-500" />
            累计扣减
          </div>
          <div className="text-3xl font-bold text-rose-600 tabular-nums mt-2.5">
            -{acc?.totalDeducted ?? 0}
          </div>
        </div>
      </div>

      {/* Ledger */}
      <section className="rounded-3xl border border-border-warm bg-surface overflow-hidden shadow-card">
        <div className="px-6 py-4 border-b border-border-subtle font-bold text-sm text-ink">
          积分流水记录
        </div>

        {(ledgerQuery.data ?? []).length === 0 ? (
          <div className="p-6">
            <EmptyState
              icon={<Coins className="w-6 h-6" />}
              title="暂无积分变动记录"
              description="完成一笔订单支付后，系统会通过异步消费自动为您发放积分。"
              actionLabel="去精选首页下单"
              actionTo="/shop"
            />
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-sm text-left">
              <thead className="bg-surface-muted/70 text-ink-muted text-xs">
                <tr>
                  <th className="px-6 py-3 font-semibold">变动类型</th>
                  <th className="px-6 py-3 font-semibold">关联订单</th>
                  <th className="px-6 py-3 font-semibold text-right">积分变动</th>
                  <th className="px-6 py-3 font-semibold text-right">变动后余额</th>
                  <th className="px-6 py-3 font-semibold text-right">时间</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-border-subtle">
                {(ledgerQuery.data ?? []).map((row) => (
                  <tr key={row.id} className="hover:bg-surface-muted/40 transition">
                    <td className="px-6 py-3.5 font-medium text-ink">{row.changeType}</td>
                    <td className="px-6 py-3.5 font-mono text-xs">
                      <Link
                        to={`/shop/orders/${row.orderNo}`}
                        className="text-brand hover:underline"
                      >
                        {row.orderNo}
                      </Link>
                    </td>
                    <td
                      className={`px-6 py-3.5 font-bold text-right tabular-nums ${
                        row.pointsDelta >= 0 ? 'text-emerald-600' : 'text-rose-600'
                      }`}
                    >
                      {row.pointsDelta >= 0 ? `+${row.pointsDelta}` : row.pointsDelta}
                    </td>
                    <td className="px-6 py-3.5 text-ink-secondary text-right tabular-nums">
                      {row.balanceAfter}
                    </td>
                    <td className="px-6 py-3.5 text-ink-muted text-xs text-right tabular-nums">
                      {formatDateTime(row.createdAt)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </div>
  )
}
