import { FormEvent, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Clock, Plus, RefreshCw, Ticket } from 'lucide-react'
import { couponApi } from '../../shared/api/endpoints'
import { StatusBadge } from '../../shared/components/StatusBadge'
import { ListCardSkeleton } from '../../shared/components/ui/Skeleton'
import { toast } from '../../shared/store/toastStore'
import { formatDateTime, formatFen } from '../../shared/utils/format'

export function AdminCouponsPage() {
  const queryClient = useQueryClient()
  const [name, setName] = useState('')
  const [minSpendYuan, setMinSpendYuan] = useState('100')
  const [discountYuan, setDiscountYuan] = useState('20')
  const [totalCount, setTotalCount] = useState('100')

  const campaignsQuery = useQuery({
    queryKey: ['coupons', 'campaigns'],
    queryFn: () => couponApi.listCampaigns(),
  })

  const createMutation = useMutation({
    mutationFn: () => {
      const now = new Date()
      const end = new Date(now.getTime() + 7 * 24 * 3600 * 1000)
      const validUntil = new Date(now.getTime() + 30 * 24 * 3600 * 1000)
      return couponApi.createCampaign({
        name: name.trim(),
        minSpendFen: Math.round(Number(minSpendYuan) * 100),
        discountFen: Math.round(Number(discountYuan) * 100),
        totalCount: Math.max(1, Number(totalCount) || 10),
        claimStartAt: new Date(now.getTime() - 60_000).toISOString(),
        claimEndAt: end.toISOString(),
        validFrom: new Date(now.getTime() - 60_000).toISOString(),
        validUntil: validUntil.toISOString(),
      })
    },
    onSuccess: (c) => {
      queryClient.invalidateQueries({ queryKey: ['coupons', 'campaigns'] })
      setName('')
      toast.success(`满减活动 #${c.campaignId}（${c.name}）已创建，买家可立即领券`)
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '创建活动失败'),
  })

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault()
    if (!name.trim()) {
      toast.error('请填写活动名称')
      return
    }
    createMutation.mutate()
  }

  const inputClass =
    'w-full rounded-xl border border-slate-200 bg-white px-3 py-2 text-sm text-slate-900 placeholder:text-slate-400 focus:outline-none focus:border-indigo-500 focus:ring-2 focus:ring-indigo-500/15'

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-slate-900">优惠券活动管理</h1>
          <p className="text-sm text-slate-500 mt-1">配置满减营销活动与发券库存，实时监控领取进度</p>
        </div>
        <button
          type="button"
          onClick={() => campaignsQuery.refetch()}
          className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200 bg-white px-3.5 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50 cursor-pointer"
        >
          <RefreshCw className={`w-3.5 h-3.5 ${campaignsQuery.isFetching ? 'animate-spin' : ''}`} />
          刷新
        </button>
      </div>

      {/* Create Campaign Form */}
      <form
        onSubmit={handleSubmit}
        className="rounded-2xl border border-slate-200/80 bg-white p-5 shadow-2xs space-y-4"
      >
        <div className="flex items-center gap-2 font-semibold text-slate-900 text-sm">
          <div className="w-6 h-6 rounded-lg bg-indigo-50 text-indigo-600 flex items-center justify-center">
            <Plus className="w-3.5 h-3.5" />
          </div>
          新建满减活动（默认立即生效，可领 7 天、有效 30 天）
        </div>
        <div className="grid grid-cols-1 md:grid-cols-5 gap-3">
          <div className="md:col-span-2">
            <label className="block text-xs font-medium text-slate-500 mb-1">活动名称 *</label>
            <input
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder="例如：周年满 100 减 20"
              className={inputClass}
            />
          </div>
          <div>
            <label className="block text-xs font-medium text-slate-500 mb-1">满额门槛（元）</label>
            <input
              value={minSpendYuan}
              onChange={(e) => setMinSpendYuan(e.target.value)}
              className={`${inputClass} tabular-nums`}
            />
          </div>
          <div>
            <label className="block text-xs font-medium text-slate-500 mb-1">减免面额（元）</label>
            <input
              value={discountYuan}
              onChange={(e) => setDiscountYuan(e.target.value)}
              className={`${inputClass} tabular-nums`}
            />
          </div>
          <div>
            <label className="block text-xs font-medium text-slate-500 mb-1">发放总量</label>
            <div className="flex gap-2">
              <input
                value={totalCount}
                onChange={(e) => setTotalCount(e.target.value)}
                className={`${inputClass} w-20 tabular-nums`}
              />
              <button
                type="submit"
                disabled={createMutation.isPending}
                className="rounded-xl bg-indigo-600 hover:bg-indigo-500 disabled:opacity-50 px-4 py-2 text-sm font-semibold text-white cursor-pointer shrink-0"
              >
                创建
              </button>
            </div>
          </div>
        </div>
      </form>

      {/* Campaigns Grid */}
      {campaignsQuery.isLoading ? (
        <ListCardSkeleton rows={2} />
      ) : (campaignsQuery.data ?? []).length === 0 ? (
        <div className="rounded-2xl border border-slate-200 bg-white p-10 text-center text-sm text-slate-400">
          暂无优惠券活动，请在上方创建首个满减活动
        </div>
      ) : (
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          {campaignsQuery.data?.map((c) => {
            const claimed = Math.max(0, c.totalCount - c.remainingCount)
            const claimedPct = c.totalCount > 0 ? Math.round((claimed / c.totalCount) * 100) : 0
            return (
              <div
                key={c.campaignId}
                className="rounded-2xl border border-slate-200/80 bg-white p-5 shadow-2xs space-y-3.5"
              >
                <div className="flex items-start justify-between gap-2">
                  <div className="flex items-center gap-2 font-semibold text-slate-900">
                    <div className="w-8 h-8 rounded-xl bg-amber-50 text-amber-600 flex items-center justify-center shrink-0">
                      <Ticket className="w-4 h-4" />
                    </div>
                    <div>
                      <div>{c.name}</div>
                      <div className="text-[11px] font-mono text-slate-400">活动 #{c.campaignId}</div>
                    </div>
                  </div>
                  <StatusBadge status={c.status} />
                </div>

                <div className="flex items-baseline justify-between bg-slate-50 rounded-xl px-4 py-3 tabular-nums">
                  <div className="text-xs text-slate-500">
                    满 <strong className="text-slate-800">{formatFen(c.minSpendFen)}</strong> 可用
                  </div>
                  <div className="text-xl font-bold text-rose-600">减 {formatFen(c.discountFen)}</div>
                </div>

                <div className="space-y-1.5">
                  <div className="flex items-center justify-between text-xs text-slate-500 tabular-nums">
                    <span>已领 {claimed} / {c.totalCount} 张</span>
                    <span className="font-semibold text-slate-700">剩余 {c.remainingCount} 张</span>
                  </div>
                  <div className="h-1.5 rounded-full bg-slate-100 overflow-hidden">
                    <div
                      className="h-full rounded-full bg-indigo-500 transition-all"
                      style={{ width: `${claimedPct}%` }}
                    />
                  </div>
                </div>

                <div className="flex items-center gap-1.5 text-xs text-slate-400 pt-1 tabular-nums">
                  <Clock className="w-3.5 h-3.5" />
                  有效期至：{formatDateTime(c.validUntil)}
                </div>
              </div>
            )
          })}
        </div>
      )}
    </div>
  )
}
