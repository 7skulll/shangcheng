import { FormEvent, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Plus, Ticket } from 'lucide-react'
import { couponApi } from '../../shared/api/endpoints'
import { formatDateTime, formatFen } from '../../shared/utils/format'

export function AdminCouponsPage() {
  const queryClient = useQueryClient()
  const [name, setName] = useState('')
  const [minSpendYuan, setMinSpendYuan] = useState('100')
  const [discountYuan, setDiscountYuan] = useState('20')
  const [totalCount, setTotalCount] = useState('100')
  const [notice, setNotice] = useState<{ type: 'ok' | 'err'; text: string } | null>(null)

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
      setNotice({ type: 'ok', text: `满减活动 #${c.campaignId}（${c.name}）已创建，买家现在可以前往领券中心领取。` })
    },
    onError: (err) => setNotice({ type: 'err', text: err instanceof Error ? err.message : '创建活动失败' }),
  })

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault()
    if (!name.trim()) {
      setNotice({ type: 'err', text: '请填写活动名称' })
      return
    }
    createMutation.mutate()
  }

  return (
    <div className="space-y-6">
      <h1 className="text-2xl font-bold text-slate-900">优惠券活动管理</h1>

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

      <form onSubmit={handleSubmit} className="rounded-xl border border-slate-200 bg-white p-5 space-y-4">
        <div className="flex items-center gap-2 font-semibold text-slate-900 text-sm">
          <Plus className="w-4 h-4 text-indigo-600" />
          新建满减活动（默认立即生效，可领 7 天、有效 30 天）
        </div>
        <div className="grid grid-cols-1 md:grid-cols-5 gap-3 text-sm">
          <input
            value={name}
            onChange={(e) => setName(e.target.value)}
            placeholder="活动名称（如 演示满100减20）"
            className="rounded-lg border border-slate-200 px-3 py-2 md:col-span-2"
          />
          <input
            value={minSpendYuan}
            onChange={(e) => setMinSpendYuan(e.target.value)}
            placeholder="满额门槛（元）"
            className="rounded-lg border border-slate-200 px-3 py-2"
          />
          <input
            value={discountYuan}
            onChange={(e) => setDiscountYuan(e.target.value)}
            placeholder="减免面额（元）"
            className="rounded-lg border border-slate-200 px-3 py-2"
          />
          <div className="flex gap-2">
            <input
              value={totalCount}
              onChange={(e) => setTotalCount(e.target.value)}
              placeholder="总量"
              className="rounded-lg border border-slate-200 px-3 py-2 w-20"
            />
            <button
              type="submit"
              disabled={createMutation.isPending}
              className="rounded-lg bg-indigo-600 hover:bg-indigo-500 px-4 py-2 text-sm font-semibold text-white cursor-pointer flex-1"
            >
              创建
            </button>
          </div>
        </div>
      </form>

      <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
        {(campaignsQuery.data ?? []).map((c) => (
          <div key={c.campaignId} className="rounded-xl border border-slate-200 bg-white p-4 space-y-2">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-1.5 font-semibold text-slate-900">
                <Ticket className="w-4 h-4 text-amber-600" />
                {c.name}
              </div>
              <span className="text-xs rounded bg-emerald-50 text-emerald-700 px-2 py-0.5">{c.status}</span>
            </div>
            <div className="text-sm text-slate-700">
              满 <strong>{formatFen(c.minSpendFen)}</strong> 减{' '}
              <strong className="text-rose-600">{formatFen(c.discountFen)}</strong> · 剩余{' '}
              <strong>
                {c.remainingCount}/{c.totalCount}
              </strong>
            </div>
            <div className="text-xs text-slate-400">有效期至：{formatDateTime(c.validUntil)}</div>
          </div>
        ))}
      </div>
    </div>
  )
}
