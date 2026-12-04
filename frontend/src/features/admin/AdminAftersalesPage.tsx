import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Check, RefreshCw, RotateCcw, X } from 'lucide-react'
import { aftersaleApi, paymentApi } from '../../shared/api/endpoints'
import { StatusBadge } from '../../shared/components/StatusBadge'
import { formatDateTime, formatFen } from '../../shared/utils/format'

export function AdminAftersalesPage() {
  const queryClient = useQueryClient()
  const [statusFilter, setStatusFilter] = useState('')
  const [notice, setNotice] = useState<{ type: 'ok' | 'err'; text: string } | null>(null)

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
      setNotice({ type: 'ok', text: `售后单 ${res.aftersaleNo} 已审核通过（当前状态：${res.status}）` })
    },
    onError: (err) => setNotice({ type: 'err', text: err instanceof Error ? err.message : '审核失败' }),
  })

  const rejectMutation = useMutation({
    mutationFn: (aftersaleNo: string) => aftersaleApi.reject(aftersaleNo, '管理员审核驳回'),
    onSuccess: (res) => {
      refreshAll()
      setNotice({ type: 'ok', text: `售后单 ${res.aftersaleNo} 已驳回` })
    },
    onError: (err) => setNotice({ type: 'err', text: err instanceof Error ? err.message : '驳回失败' }),
  })

  const acceptReturnMutation = useMutation({
    mutationFn: (aftersaleNo: string) => aftersaleApi.acceptReturn(aftersaleNo, '退货已验收完好'),
    onSuccess: (res) => {
      refreshAll()
      setNotice({ type: 'ok', text: `售后单 ${res.aftersaleNo} 退货验收通过，可发起渠道退款` })
    },
    onError: (err) => setNotice({ type: 'err', text: err instanceof Error ? err.message : '验收失败' }),
  })

  const refundMutation = useMutation({
    mutationFn: (aftersaleNo: string) => paymentApi.demoChannelRefund(aftersaleNo),
    onSuccess: (_res, aftersaleNo) => {
      refreshAll()
      setNotice({ type: 'ok', text: `售后单 ${aftersaleNo} 已通过 TEST_PAY 渠道完成退款（并已记入对账账本）` })
    },
    onError: (err) => setNotice({ type: 'err', text: err instanceof Error ? err.message : '渠道退款失败' }),
  })

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-2xl font-bold text-slate-900">售后审核与渠道退款</h1>
        <button
          type="button"
          onClick={() => listQuery.refetch()}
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

      <div className="flex flex-wrap gap-2">
        {['', 'REQUESTED', 'RETURN_PENDING', 'REFUND_PENDING', 'REFUNDED', 'REJECTED'].map((st) => (
          <button
            key={st || 'ALL'}
            type="button"
            onClick={() => setStatusFilter(st)}
            className={`rounded-full px-3.5 py-1 text-xs font-medium cursor-pointer ${
              statusFilter === st
                ? 'bg-indigo-600 text-white'
                : 'bg-white border border-slate-200 text-slate-600 hover:bg-slate-50'
            }`}
          >
            {st || '全部'}
          </button>
        ))}
      </div>

      <div className="space-y-3">
        {(listQuery.data ?? []).map((t) => (
          <div key={t.aftersaleNo} className="rounded-xl border border-slate-200 bg-white p-5 space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2 text-sm">
                <span className="font-mono text-xs font-semibold text-slate-800">{t.aftersaleNo}</span>
                <span className="rounded bg-slate-100 px-2 py-0.5 text-xs text-slate-600">
                  {t.type === 'REFUND_ONLY' ? '仅退款' : '退货退款'}
                </span>
                <span className="font-mono text-xs text-slate-500">订单 {t.orderNo}</span>
              </div>
              <StatusBadge status={t.status} />
            </div>

            <div className="text-sm text-slate-600 flex flex-wrap justify-between gap-2">
              <div>原因：{t.reason || '—'}</div>
              <div>
                退款金额：<strong className="text-purple-700">{formatFen(t.refundAmount, t.currency)}</strong>
              </div>
            </div>

            {t.returnShipment && (
              <div className="text-xs text-sky-800 bg-sky-50 rounded-lg px-3 py-2">
                买家退货物流：{t.returnShipment.carrier} · {t.returnShipment.trackingNo}（提交于{' '}
                {formatDateTime(t.returnShipment.submittedAt)}）
              </div>
            )}

            <div className="flex flex-wrap items-center justify-between gap-2 border-t border-slate-100 pt-3">
              <span className="text-xs text-slate-400">申请时间：{formatDateTime(t.createdAt)}</span>
              <div className="flex flex-wrap gap-2">
                {t.status === 'REQUESTED' && (
                  <>
                    <button
                      type="button"
                      disabled={approveMutation.isPending}
                      onClick={() => approveMutation.mutate(t.aftersaleNo)}
                      className="inline-flex items-center gap-1 rounded-lg bg-emerald-600 hover:bg-emerald-500 px-3 py-1.5 text-xs font-semibold text-white cursor-pointer"
                    >
                      <Check className="w-3.5 h-3.5" />
                      审核通过
                    </button>
                    <button
                      type="button"
                      disabled={rejectMutation.isPending}
                      onClick={() => rejectMutation.mutate(t.aftersaleNo)}
                      className="inline-flex items-center gap-1 rounded-lg bg-rose-600 hover:bg-rose-500 px-3 py-1.5 text-xs font-semibold text-white cursor-pointer"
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
                    className="rounded-lg bg-sky-600 hover:bg-sky-500 px-3 py-1.5 text-xs font-semibold text-white cursor-pointer"
                  >
                    确认退货验收
                  </button>
                )}
                {t.status === 'REFUND_PENDING' && (
                  <button
                    type="button"
                    disabled={refundMutation.isPending}
                    onClick={() => refundMutation.mutate(t.aftersaleNo)}
                    className="inline-flex items-center gap-1 rounded-lg bg-purple-600 hover:bg-purple-500 px-3 py-1.5 text-xs font-semibold text-white cursor-pointer"
                  >
                    <RotateCcw className="w-3.5 h-3.5" />
                    执行 TEST_PAY 渠道退款
                  </button>
                )}
              </div>
            </div>
          </div>
        ))}
        {listQuery.data && listQuery.data.length === 0 && (
          <div className="rounded-xl border border-slate-200 bg-white p-8 text-center text-sm text-slate-400">
            暂无售后工单
          </div>
        )}
      </div>
    </div>
  )
}
