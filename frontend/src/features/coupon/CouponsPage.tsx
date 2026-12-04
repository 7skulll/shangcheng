import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Clock, RefreshCw, Sparkles, Ticket, Wallet } from 'lucide-react'
import { Link, useNavigate } from 'react-router-dom'
import { couponApi } from '../../shared/api/endpoints'
import { StatusBadge } from '../../shared/components/StatusBadge'
import { EmptyState } from '../../shared/components/ui/EmptyState'
import { ListCardSkeleton } from '../../shared/components/ui/Skeleton'
import { useAuthStore } from '../../shared/store/authStore'
import { toast } from '../../shared/store/toastStore'
import { formatDateTime, formatFen } from '../../shared/utils/format'

export function CouponsPage() {
  const session = useAuthStore((s) => s.session)
  const queryClient = useQueryClient()
  const navigate = useNavigate()

  const campaignsQuery = useQuery({
    queryKey: ['coupons', 'campaigns'],
    queryFn: () => couponApi.listCampaigns(),
  })

  const myCouponsQuery = useQuery({
    queryKey: ['coupons', 'my'],
    queryFn: () => couponApi.listMy(),
    enabled: Boolean(session),
  })

  const claimMutation = useMutation({
    mutationFn: (campaignId: number) => couponApi.claim(campaignId),
    onSuccess: (res) => {
      queryClient.invalidateQueries({ queryKey: ['coupons', 'campaigns'] })
      queryClient.invalidateQueries({ queryKey: ['coupons', 'my'] })
      toast.success(
        `领券成功！满 ${formatFen(res.minSpendFen)} 减 ${formatFen(res.discountFen)}（券 #${res.couponId}）`,
        { actionLabel: '去逛商品使用 →', actionTo: '/shop' },
      )
    },
    onError: (err) => {
      toast.error(err instanceof Error ? err.message : '领券失败')
    },
  })

  return (
    <div className="space-y-9">
      {/* Header */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-ink">领券中心</h1>
          <p className="text-sm text-ink-secondary mt-1">
            领取限时满减优惠券，下单结算时自动筛选可用面额一键抵扣
          </p>
        </div>
        <button
          type="button"
          onClick={() => {
            campaignsQuery.refetch()
            if (session) myCouponsQuery.refetch()
          }}
          className="inline-flex items-center gap-1.5 rounded-full border border-border-warm bg-surface px-4 py-2 text-sm font-medium text-ink-secondary hover:text-ink cursor-pointer"
        >
          <RefreshCw
            className={`w-3.5 h-3.5 ${campaignsQuery.isFetching || myCouponsQuery.isFetching ? 'animate-spin' : ''}`}
          />
          刷新活动
        </button>
      </div>

      {/* Active Campaigns */}
      <section className="space-y-4">
        <div className="flex items-center gap-2">
          <Sparkles className="w-4 h-4 text-brand" />
          <h2 className="text-lg font-bold text-ink">可领取满减活动</h2>
        </div>

        {campaignsQuery.isLoading ? (
          <ListCardSkeleton rows={2} />
        ) : (campaignsQuery.data ?? []).length === 0 ? (
          <EmptyState
            icon={<Ticket className="w-6 h-6" />}
            title="暂无进行中的满减活动"
            description="可切换管理员身份在「运营管理台 → 优惠券活动」中创建新的满减券活动。"
          />
        ) : (
          <div className="grid grid-cols-1 md:grid-cols-2 gap-5">
            {campaignsQuery.data?.map((c) => {
              const remainRatio = c.totalCount > 0 ? Math.min(100, Math.round((c.remainingCount / c.totalCount) * 100)) : 0
              const soldOut = c.remainingCount <= 0

              return (
                <div
                  key={c.campaignId}
                  className="coupon-card rounded-2xl border border-brand-border bg-surface shadow-card hover:shadow-card-hover transition overflow-hidden flex flex-col sm:flex-row"
                >
                  {/* Left Ticket Face Value */}
                  <div className="sm:w-40 shrink-0 bg-gradient-to-br from-[#D95D24] to-[#B43D12] text-white p-5 flex flex-col items-center justify-center text-center relative">
                    <div className="text-[11px] uppercase tracking-widest text-amber-100/90 font-medium">
                      满减优惠券
                    </div>
                    <div className="text-3xl font-extrabold tabular-nums mt-1 leading-none">
                      {formatFen(c.discountFen)}
                    </div>
                    <div className="mt-2 rounded-full bg-white/15 px-2.5 py-0.5 text-[11px] font-medium">
                      满 {formatFen(c.minSpendFen)} 可用
                    </div>
                  </div>

                  {/* Right Details */}
                  <div className="flex-1 p-5 sm:border-l sm:border-dashed sm:border-brand-border flex flex-col justify-between gap-3">
                    <div>
                      <div className="font-bold text-ink text-base">{c.name}</div>
                      <div className="mt-2 space-y-1.5">
                        <div className="flex items-center justify-between text-xs text-ink-secondary tabular-nums">
                          <span>剩余可领</span>
                          <span className="font-semibold text-brand-strong">
                            {c.remainingCount} / {c.totalCount} 张
                          </span>
                        </div>
                        <div className="h-1.5 rounded-full bg-surface-muted overflow-hidden">
                          <div
                            className="h-full rounded-full bg-brand transition-all"
                            style={{ width: `${remainRatio}%` }}
                          />
                        </div>
                      </div>
                    </div>

                    <div className="flex flex-wrap items-center justify-between gap-2 pt-2 border-t border-border-subtle">
                      <span className="inline-flex items-center gap-1 text-[11px] text-ink-muted tabular-nums">
                        <Clock className="w-3 h-3" />
                        有效至 {formatDateTime(c.validUntil)}
                      </span>
                      <button
                        type="button"
                        disabled={soldOut || claimMutation.isPending}
                        onClick={() => {
                          if (!session) {
                            toast.info('请先登录后领取优惠券')
                            navigate('/login', { state: { from: '/shop/coupons' } })
                            return
                          }
                          claimMutation.mutate(c.campaignId)
                        }}
                        className="rounded-full bg-brand hover:bg-brand-hover disabled:opacity-40 px-4 py-1.5 text-xs font-semibold text-white cursor-pointer"
                      >
                        {soldOut ? '已领完' : '立即领取'}
                      </button>
                    </div>
                  </div>
                </div>
              )
            })}
          </div>
        )}
      </section>

      {/* My Coupon Wallet */}
      <section className="space-y-4">
        <div className="flex items-center gap-2">
          <Wallet className="w-4 h-4 text-brand" />
          <h2 className="text-lg font-bold text-ink">我的卡包</h2>
          {session && myCouponsQuery.data && (
            <span className="rounded-full bg-surface-muted px-2.5 py-0.5 text-xs font-semibold text-ink-secondary tabular-nums">
              {myCouponsQuery.data.length} 张
            </span>
          )}
        </div>

        {!session ? (
          <div className="rounded-2xl border border-border-warm bg-surface p-6 text-sm text-ink-secondary shadow-card flex flex-wrap items-center justify-between gap-3">
            <span>登录后即可查看您已领取的优惠券与有效期。</span>
            <Link
              to="/login"
              state={{ from: '/shop/coupons' }}
              className="rounded-full bg-brand hover:bg-brand-hover px-4 py-1.5 text-xs font-semibold text-white"
            >
              立即登录
            </Link>
          </div>
        ) : myCouponsQuery.isLoading ? (
          <ListCardSkeleton rows={2} />
        ) : (myCouponsQuery.data ?? []).length === 0 ? (
          <EmptyState
            icon={<Wallet className="w-6 h-6" />}
            title="卡包里还没有优惠券"
            description="在上方挑选心仪的满减活动一键领取，下单时即可抵扣现金。"
          />
        ) : (
          <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4">
            {myCouponsQuery.data?.map((uc) => {
              const usable = uc.status === 'UNUSED' || uc.status === 'AVAILABLE'
              return (
                <div
                  key={uc.couponId}
                  className={`rounded-2xl border bg-surface p-5 shadow-card flex flex-col justify-between gap-3 ${
                    usable ? 'border-brand-border/80' : 'border-border-warm opacity-75'
                  }`}
                >
                  <div className="flex items-start justify-between gap-2">
                    <div>
                      <div
                        className={`text-2xl font-bold tabular-nums ${
                          usable ? 'text-brand' : 'text-ink-muted'
                        }`}
                      >
                        减 {formatFen(uc.discountFen)}
                      </div>
                      <div className="text-xs text-ink-secondary mt-1">
                        满 {formatFen(uc.minSpendFen)} 可用 · 券 #{uc.couponId}
                      </div>
                    </div>
                    <StatusBadge status={uc.status} />
                  </div>

                  <div className="text-xs text-ink-muted space-y-1 border-t border-dashed border-border-warm pt-3">
                    <div className="tabular-nums">有效期至：{formatDateTime(uc.validUntil)}</div>
                    {uc.lockedOrderNo && (
                      <div>
                        关联订单：
                        <Link
                          to={`/shop/orders/${uc.lockedOrderNo}`}
                          className="font-mono text-brand hover:underline"
                        >
                          {uc.lockedOrderNo}
                        </Link>
                      </div>
                    )}
                  </div>
                </div>
              )
            })}
          </div>
        )}
      </section>
    </div>
  )
}
