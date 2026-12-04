import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { RefreshCw, Ticket } from 'lucide-react'
import { couponApi } from '../../shared/api/endpoints'
import { StatusBadge } from '../../shared/components/StatusBadge'
import { useAuthStore } from '../../shared/store/authStore'
import { formatDateTime, formatFen } from '../../shared/utils/format'

export function CouponsPage() {
  const session = useAuthStore((s) => s.session)
  const queryClient = useQueryClient()
  const [notice, setNotice] = useState<{ type: 'ok' | 'err'; text: string } | null>(null)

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
      setNotice({
        type: 'ok',
        text: `领券成功（券号 #${res.couponId}，满 ${formatFen(res.minSpendFen)} 减 ${formatFen(res.discountFen)}）`,
      })
    },
    onError: (err) => {
      setNotice({ type: 'err', text: err instanceof Error ? err.message : '领券失败' })
    },
  })

  return (
    <div className="space-y-8">
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-2xl font-bold text-slate-900">领券中心</h1>
          <p className="text-sm text-slate-500 mt-1">领取满减优惠券，下单结算时自动匹配可用券</p>
        </div>
        <button
          type="button"
          onClick={() => {
            campaignsQuery.refetch()
            if (session) myCouponsQuery.refetch()
          }}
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

      {/* Active Campaigns */}
      <section className="space-y-3">
        <h2 className="text-lg font-semibold text-slate-900">可领取活动</h2>
        {(campaignsQuery.data ?? []).length === 0 ? (
          <div className="rounded-xl border border-slate-200 bg-white p-8 text-center text-sm text-slate-500">
            暂无进行中的满减活动。管理员可在「管理台 → 优惠券活动」创建活动。
          </div>
        ) : (
          <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4">
            {campaignsQuery.data?.map((c) => (
              <div
                key={c.campaignId}
                className="rounded-xl border border-amber-200 bg-gradient-to-br from-amber-50 to-white p-5 flex flex-col justify-between gap-4"
              >
                <div className="flex items-start justify-between gap-3">
                  <div>
                    <div className="flex items-center gap-1.5 text-amber-800 font-semibold">
                      <Ticket className="w-4 h-4" />
                      {c.name}
                    </div>
                    <div className="text-2xl font-bold text-rose-600 mt-2">
                      减 {formatFen(c.discountFen)}
                    </div>
                    <div className="text-xs text-slate-600 mt-0.5">
                      满 {formatFen(c.minSpendFen)} 可用 · 剩余 {c.remainingCount}/{c.totalCount} 张
                    </div>
                  </div>
                </div>

                <div className="space-y-2 border-t border-amber-100 pt-3">
                  <div className="text-xs text-slate-500">
                    有效期至：{formatDateTime(c.validUntil)}
                  </div>
                  <button
                    type="button"
                    disabled={!session || c.remainingCount <= 0 || claimMutation.isPending}
                    onClick={() => claimMutation.mutate(c.campaignId)}
                    className="w-full rounded-lg bg-rose-600 hover:bg-rose-500 disabled:opacity-40 py-2 text-xs font-semibold text-white cursor-pointer"
                  >
                    {!session ? '请先切换买家身份' : c.remainingCount <= 0 ? '已领完' : '立即领取'}
                  </button>
                </div>
              </div>
            ))}
          </div>
        )}
      </section>

      {/* My Coupons */}
      <section className="space-y-3">
        <h2 className="text-lg font-semibold text-slate-900">我的优惠券</h2>
        {!session ? (
          <div className="rounded-xl border border-slate-200 bg-white p-6 text-sm text-slate-500">
            请先点击顶部「切换买家 (buyer_demo)」查看已领取的优惠券。
          </div>
        ) : (myCouponsQuery.data ?? []).length === 0 ? (
          <div className="rounded-xl border border-slate-200 bg-white p-6 text-sm text-slate-500">
            您还没有领取任何优惠券。
          </div>
        ) : (
          <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4">
            {myCouponsQuery.data?.map((uc) => (
              <div
                key={uc.couponId}
                className="rounded-xl border border-slate-200 bg-white p-4 flex flex-col justify-between gap-3"
              >
                <div className="flex items-start justify-between gap-2">
                  <div>
                    <div className="text-xl font-bold text-slate-900">减 {formatFen(uc.discountFen)}</div>
                    <div className="text-xs text-slate-500 mt-0.5">
                      满 {formatFen(uc.minSpendFen)} 可用 · 券 #{uc.couponId}
                    </div>
                  </div>
                  <StatusBadge status={uc.status} />
                </div>
                <div className="text-xs text-slate-400 space-y-0.5 border-t border-slate-100 pt-2">
                  <div>有效期至：{formatDateTime(uc.validUntil)}</div>
                  {uc.lockedOrderNo && <div>关联订单：{uc.lockedOrderNo}</div>}
                </div>
              </div>
            ))}
          </div>
        )}
      </section>
    </div>
  )
}
