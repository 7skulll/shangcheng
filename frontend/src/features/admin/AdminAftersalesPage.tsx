import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Check, PackageCheck, RefreshCw, RotateCcw, Truck, X } from 'lucide-react'
import { aftersaleApi, paymentApi } from '../../shared/api/endpoints'
import { StatusBadge } from '../../shared/components/StatusBadge'
import { ListCardSkeleton } from '../../shared/components/ui/Skeleton'
import { toast } from '../../shared/store/toastStore'
import { formatDateTime, formatFen } from '../../shared/utils/format'

const AFTERSALE_TABS = [
  { key: '', label: '全部工单' },
  { key: 'REQUESTED', label: '待审核' },
  { key: 'RETURN_PENDING', label: '待寄回/验收' },
  { key: 'REFUND_PENDING', label: '待退款' },
  { key: 'REFUNDED', label: '已退款' },
  { key: 'REJECTED', label: '已拒绝' },
]

export function AdminAftersalesPage() {
  const queryClient = useQueryClient()
  const [statusFilter, setStatusFilter] = useState('')

  const listQuery = useQuery({
    queryKey: ['admin', 'aftersales', statusFilter],
    queryFn: () => aftersaleApi.listAdmin(statusFilter || undefined),
  })

  const refreshAll = () => {
    queryClient.invalidateQueries({ queryKey: ['admin', 'aftersales'] })
    queryClient.invalidateQueries({ queryKey: ['admin', 'orders'] })
  }

  const approveMutation = useMutation({
    mutationFn: (aftersaleNo: string) => aftersaleApi.approve(aftersaleNo, '管理员审核通过'),
    onSuccess: (res) => {
      refreshAll()
      toast.success(`售后单 ${res.aftersaleNo} 已审核通过`)
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '审核失败'),
  })

  const rejectMutation = useMutation({
    mutationFn: (aftersaleNo: string) => aftersaleApi.reject(aftersaleNo, '管理员审核驳回'),
    onSuccess: (res) => {
      refreshAll()
      toast.info(`售后单 ${res.aftersaleNo} 已驳回`)
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '驳回失败'),
  })

  const acceptReturnMutation = useMutation({
    mutationFn: (aftersaleNo: string) => aftersaleApi.acceptReturn(aftersaleNo, '退货已验收完好'),
    onSuccess: (res) => {
      refreshAll()
      toast.success(`售后单 ${res.aftersaleNo} 退货验收通过，可发起渠道退款`)
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '验收失败'),
  })

  const refundMutation = useMutation({
    mutationFn: (aftersaleNo: string) => paymentApi.demoChannelRefund(aftersaleNo),
    onSuccess: (_res, aftersaleNo) => {
      refreshAll()
      toast.success(`售后单 ${aftersaleNo} 已通过 TEST_PAY 渠道完成退款并记入对账账本`)
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '渠道退款失败'),
  })

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-slate-900">售后审核与渠道退款</h1>
          <p className="text-sm text-slate-500 mt-1">审核仅退款/退货退款工单，完成退货验收与演示渠道退款</p>
        </div>
        <button
          type="button"
          onClick={() => listQuery.refetch()}
          className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200 bg-white px-3.5 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50 cursor-pointer"
        >
          <RefreshCw className={`w-3.5 h-3.5 ${listQuery.isFetching ? 'animate-spin' : ''}`} />
          刷新
        </button>
      </div>

      {/* Filter Tabs */}
      <div className="flex flex-wrap gap-2">
        {AFTERSALE_TABS.map((tab) => (
          <button
            key={tab.key || 'ALL'}
            type="button"
            onClick={() => setStatusFilter(tab.key)}
            className={`rounded-full px-4 py-1.5 text-xs font-medium cursor-pointer transition ${
              statusFilter === tab.key
                ? 'bg-indigo-600 text-white shadow-2xs'
                : 'bg-white border border-slate-200 text-slate-600 hover:bg-slate-50'
            }`}
          >
            {tab.label}
          </button>
        ))}
      </div>

      {listQuery.isLoading ? (
        <ListCardSkeleton rows={3} />
      ) : (
        <div className="space-y-3.5">
          {(listQuery.data ?? []).map((t) => (
            <article
              key={t.aftersaleNo}
              className="rounded-2xl border border-slate-200/80 bg-white p-5 shadow-2xs space-y-4"
            >
              <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-100 pb-3">
                <div className="flex flex-wrap items-center gap-2 text-sm">
                  <span className="font-mono text-xs font-semibold text-slate-900">
                    {t.aftersaleNo}
                  </span>
                  <span className="rounded-md bg-slate-100 px-2 py-0.5 text-[11px] font-medium text-slate-700">
                    {t.type === 'REFUND_ONLY' ? '仅退款' : '退货退款'}
                  </span>
                  <span className="font-mono text-xs text-slate-500">订单 {t.orderNo}</span>
                </div>
                <StatusBadge status={t.status} />
              </div>

              <div className="flex flex-wrap items-center justify-between gap-3 text-sm">
                <div className="text-slate-600">
                  <span className="text-slate-400">申请原因：</span>
                  {t.reason || '—'}
                </div>
                <div className="text-right shrink-0">
                  <div className="text-[11px] text-slate-400">退款金额</div>
                  <div className="text-base font-bold text-purple-700 tabular-nums">
                    {formatFen(t.refundAmount, t.currency)}
                  </div>
                </div>
              </div>

              {t.returnShipment && (
                <div className="text-xs text-sky-900 bg-sky-50 border border-sky-200/70 rounded-xl px-3.5 py-2.5 flex items-center gap-2">
                  <Truck className="w-4 h-4 text-sky-600 shrink-0" />
                  <span>
                    买家退货物流：<strong>{t.returnShipment.carrier}</strong> ·{' '}
                    <span className="font-mono">{t.returnShipment.trackingNo}</span>（提交于{' '}
                    {formatDateTime(t.returnShipment.submittedAt)}）
                  </span>
                </div>
              )}

              <div className="flex flex-wrap items-center justify-between gap-3 border-t border-slate-100 pt-3">
                <span className="text-xs text-slate-400 tabular-nums">
                  申请时间：{formatDateTime(t.createdAt)}
                </span>
                <div className="flex flex-wrap gap-2">
                  {t.status === 'REQUESTED' && (
                    <>
                      <button
                        type="button"
                        disabled={approveMutation.isPending}
                        onClick={() => approveMutation.mutate(t.aftersaleNo)}
                        className="inline-flex items-center gap-1 rounded-xl bg-emerald-600 hover:bg-emerald-500 px-3.5 py-1.5 text-xs font-semibold text-white cursor-pointer"
                      >
                        <Check className="w-3.5 h-3.5" />
                        审核通过
                      </button>
                      <button
                        type="button"
                        disabled={rejectMutation.isPending}
                        onClick={() => rejectMutation.mutate(t.aftersaleNo)}
                        className="inline-flex items-center gap-1 rounded-xl bg-rose-600 hover:bg-rose-500 px-3.5 py-1.5 text-xs font-semibold text-white cursor-pointer"
                      >
                        <X className="w-3.5 h-3.5" />
                        驳回
                      </button>
                    </>
                  )}
                  {t.status === 'RETURN_PENDING' && t.returnShipment && (
                    <button
                      type="button"
                      disabled={acceptReturnMutation.isPending}
                      onClick={() => acceptReturnMutation.mutate(t.aftersaleNo)}
                      className="inline-flex items-center gap-1.5 rounded-xl bg-sky-600 hover:bg-sky-500 px-3.5 py-1.5 text-xs font-semibold text-white cursor-pointer"
                    >
                      <PackageCheck className="w-3.5 h-3.5" />
                      确认退货验收
                    </button>
                  )}
                  {t.status === 'REFUND_PENDING' && (
                    <button
                      type="button"
                      disabled={refundMutation.isPending}
                      onClick={() => refundMutation.mutate(t.aftersaleNo)}
                      className="inline-flex items-center gap-1.5 rounded-xl bg-purple-600 hover:bg-purple-500 px-3.5 py-1.5 text-xs font-semibold text-white cursor-pointer"
                    >
                      <RotateCcw className="w-3.5 h-3.5" />
                      执行 TEST_PAY 渠道退款
                    </button>
                  )}
                </div>
              </div>
            </article>
          ))}

          {listQuery.data && listQuery.data.length === 0 && (
            <div className="rounded-2xl border border-slate-200 bg-white p-10 text-center text-sm text-slate-400">
              当前筛选下暂无售后工单
            </div>
          )}
        </div>
      )}
    </div>
  )
}
