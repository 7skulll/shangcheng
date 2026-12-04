import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Calendar, CheckCircle2, Download, RefreshCw } from 'lucide-react'
import { reconciliationApi } from '../../shared/api/endpoints'
import { StatusBadge } from '../../shared/components/StatusBadge'
import { toast } from '../../shared/store/toastStore'
import { formatDateTime, formatFen } from '../../shared/utils/format'

export function AdminReconciliationPage() {
  const queryClient = useQueryClient()
  const todayUtc = new Date().toISOString().slice(0, 10)
  const [billDate, setBillDate] = useState(todayUtc)
  const [selectedBatchNo, setSelectedBatchNo] = useState<string | undefined>(undefined)

  const batchesQuery = useQuery({
    queryKey: ['admin', 'reconciliation', 'batches'],
    queryFn: () => reconciliationApi.listBatches(),
  })

  const discrepanciesQuery = useQuery({
    queryKey: ['admin', 'reconciliation', 'discrepancies', selectedBatchNo],
    queryFn: () => reconciliationApi.listDiscrepancies(selectedBatchNo),
  })

  const fetchMutation = useMutation({
    mutationFn: () => reconciliationApi.fetchBill(billDate),
    onSuccess: (batch) => {
      queryClient.invalidateQueries({ queryKey: ['admin', 'reconciliation'] })
      setSelectedBatchNo(batch.batchNo)
      toast.success(
        `已完成 ${batch.billDate} 对账：渠道 ${batch.totalBillRecords} 条，匹配 ${batch.matchedCount} 条，差异 ${batch.discrepancyCount} 条`,
      )
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '拉取账单对账失败'),
  })

  const resolveMutation = useMutation({
    mutationFn: ({ no, action }: { no: string; action: string }) =>
      reconciliationApi.resolveDiscrepancy(no, action, `管理台演示处置：${action}`),
    onSuccess: (_res, vars) => {
      queryClient.invalidateQueries({ queryKey: ['admin', 'reconciliation'] })
      toast.success(`差异单 ${vars.no} 已执行处置：${vars.action}`)
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '差异处置失败'),
  })

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-slate-900">账单对账与差异处置</h1>
          <p className="text-sm text-slate-500 mt-1">
            拉取演示支付渠道账单，自动核对本地支付/退款流水并支持一键补单处置
          </p>
        </div>
        <button
          type="button"
          onClick={() => {
            batchesQuery.refetch()
            discrepanciesQuery.refetch()
          }}
          className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200 bg-white px-3.5 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50 cursor-pointer"
        >
          <RefreshCw
            className={`w-3.5 h-3.5 ${batchesQuery.isFetching || discrepanciesQuery.isFetching ? 'animate-spin' : ''}`}
          />
          刷新
        </button>
      </div>

      {/* Auto fetch toolbar */}
      <div className="rounded-2xl border border-slate-200/80 bg-white p-5 shadow-2xs flex flex-wrap items-center justify-between gap-4">
        <div className="flex flex-wrap items-center gap-3">
          <span className="inline-flex items-center gap-1.5 text-sm font-medium text-slate-700">
            <Calendar className="w-4 h-4 text-indigo-600" />
            对账日期（UTC）
          </span>
          <input
            type="date"
            value={billDate}
            onChange={(e) => setBillDate(e.target.value)}
            className="rounded-xl border border-slate-200 bg-white px-3 py-2 text-sm tabular-nums focus:outline-none focus:border-indigo-500"
          />
        </div>
        <button
          type="button"
          disabled={fetchMutation.isPending}
          onClick={() => fetchMutation.mutate()}
          className="inline-flex items-center gap-2 rounded-xl bg-indigo-600 hover:bg-indigo-500 disabled:opacity-50 px-5 py-2.5 text-sm font-semibold text-white shadow-2xs cursor-pointer"
        >
          <Download className="w-4 h-4" />
          {fetchMutation.isPending ? '正在拉取并对账...' : '一键拉取 TEST_PAY 账单并对账'}
        </button>
      </div>

      {/* Batches */}
      <section className="rounded-2xl border border-slate-200/80 bg-white overflow-hidden shadow-2xs">
        <div className="px-5 py-4 border-b border-slate-200/80 flex items-center justify-between">
          <h2 className="font-semibold text-sm text-slate-900">对账批次列表</h2>
          <span className="text-xs text-slate-400">点击任意批次筛选下方差异清单</span>
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-sm text-left">
            <thead className="bg-slate-50/80 text-slate-500 text-xs">
              <tr>
                <th className="px-5 py-3 font-semibold">批次号</th>
                <th className="px-5 py-3 font-semibold">日期 / 渠道</th>
                <th className="px-5 py-3 font-semibold text-right">渠道 / 本地 / 匹配</th>
                <th className="px-5 py-3 font-semibold text-right">差异数</th>
                <th className="px-5 py-3 font-semibold text-right">完成时间</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {(batchesQuery.data ?? []).map((b) => {
                const active = selectedBatchNo === b.batchNo
                return (
                  <tr
                    key={b.batchNo}
                    onClick={() => setSelectedBatchNo(b.batchNo)}
                    className={`cursor-pointer transition ${
                      active ? 'bg-indigo-50/70' : 'hover:bg-slate-50'
                    }`}
                  >
                    <td className="px-5 py-3 font-mono text-xs font-medium text-slate-800">
                      {b.batchNo}
                    </td>
                    <td className="px-5 py-3 text-xs text-slate-600 tabular-nums">
                      {b.billDate} · <span className="font-medium text-slate-800">{b.channel}</span>
                    </td>
                    <td className="px-5 py-3 text-xs text-right tabular-nums text-slate-600">
                      {b.totalBillRecords} / {b.totalLocalRecords} /{' '}
                      <strong className="text-emerald-700">{b.matchedCount}</strong>
                    </td>
                    <td className="px-5 py-3 text-right tabular-nums">
                      <span
                        className={`inline-flex items-center rounded-full px-2 py-0.5 text-xs font-semibold ${
                          b.discrepancyCount > 0
                            ? 'bg-rose-50 text-rose-700'
                            : 'bg-emerald-50 text-emerald-700'
                        }`}
                      >
                        {b.discrepancyCount}
                      </span>
                    </td>
                    <td className="px-5 py-3 text-xs text-slate-500 text-right tabular-nums">
                      {formatDateTime(b.completedAt)}
                    </td>
                  </tr>
                )
              })}
              {batchesQuery.data && batchesQuery.data.length === 0 && (
                <tr>
                  <td colSpan={5} className="px-5 py-10 text-center text-slate-400 text-sm">
                    暂无对账批次，请点击上方按钮拉取演示账单
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      </section>

      {/* Discrepancies */}
      <section className="rounded-2xl border border-slate-200/80 bg-white overflow-hidden shadow-2xs">
        <div className="px-5 py-4 border-b border-slate-200/80 flex items-center justify-between gap-2">
          <h2 className="font-semibold text-sm text-slate-900">
            差异清单 {selectedBatchNo ? `（批次 ${selectedBatchNo}）` : '（全部批次）'}
          </h2>
          {selectedBatchNo && (
            <button
              type="button"
              onClick={() => setSelectedBatchNo(undefined)}
              className="text-xs font-medium text-indigo-600 hover:underline cursor-pointer"
            >
              查看全部差异
            </button>
          )}
        </div>

        <div className="divide-y divide-slate-100">
          {(discrepanciesQuery.data ?? []).map((d) => (
            <div
              key={d.discrepancyNo}
              className="p-5 flex flex-wrap items-center justify-between gap-4 text-sm"
            >
              <div className="space-y-2 min-w-0">
                <div className="flex flex-wrap items-center gap-2">
                  <span className="font-mono text-xs font-semibold text-slate-900">
                    {d.discrepancyNo}
                  </span>
                  <span className="rounded-full bg-rose-50 border border-rose-200/80 text-rose-700 px-2.5 py-0.5 text-[11px] font-semibold">
                    {d.discrepancyType}
                  </span>
                  <StatusBadge status={d.status} />
                </div>
                <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-slate-500 tabular-nums">
                  <span>
                    订单 <strong className="font-mono text-slate-700">{d.orderNo ?? '—'}</strong>
                  </span>
                  <span>
                    金额：渠道 {formatFen(d.channelAmount, d.currency)} / 本地{' '}
                    {formatFen(d.localAmount, d.currency)}
                  </span>
                  <span>
                    状态：渠道 {d.channelStatus ?? '—'} / 本地 {d.localStatus ?? '—'}
                  </span>
                </div>
              </div>

              {d.status === 'OPEN' && (
                <div className="flex flex-wrap gap-2 shrink-0">
                  {d.discrepancyType === 'STATUS_LAG' && d.bizType === 'PAYMENT' && (
                    <button
                      type="button"
                      disabled={resolveMutation.isPending}
                      onClick={() =>
                        resolveMutation.mutate({ no: d.discrepancyNo, action: 'COMPENSATE_PAYMENT' })
                      }
                      className="rounded-xl bg-emerald-600 hover:bg-emerald-500 px-3 py-1.5 text-xs font-semibold text-white cursor-pointer"
                    >
                      补单确认支付
                    </button>
                  )}
                  {d.discrepancyType === 'STATUS_LAG' && d.bizType === 'REFUND' && (
                    <button
                      type="button"
                      disabled={resolveMutation.isPending}
                      onClick={() =>
                        resolveMutation.mutate({ no: d.discrepancyNo, action: 'COMPENSATE_REFUND' })
                      }
                      className="rounded-xl bg-purple-600 hover:bg-purple-500 px-3 py-1.5 text-xs font-semibold text-white cursor-pointer"
                    >
                      补单确认退款
                    </button>
                  )}
                  <button
                    type="button"
                    disabled={resolveMutation.isPending}
                    onClick={() =>
                      resolveMutation.mutate({ no: d.discrepancyNo, action: 'MANUAL_RESOLVE' })
                    }
                    className="rounded-xl border border-slate-200 hover:bg-slate-50 px-3 py-1.5 text-xs font-medium text-slate-700 cursor-pointer"
                  >
                    人工已处理
                  </button>
                  <button
                    type="button"
                    disabled={resolveMutation.isPending}
                    onClick={() =>
                      resolveMutation.mutate({ no: d.discrepancyNo, action: 'MARK_IGNORED' })
                    }
                    className="rounded-xl border border-slate-200 hover:bg-slate-50 px-3 py-1.5 text-xs text-slate-500 cursor-pointer"
                  >
                    忽略
                  </button>
                </div>
              )}
            </div>
          ))}

          {discrepanciesQuery.data && discrepanciesQuery.data.length === 0 && (
            <div className="p-10 text-center space-y-2">
              <CheckCircle2 className="w-8 h-8 text-emerald-500 mx-auto" />
              <div className="text-sm font-medium text-slate-600">账实一致，暂无对账差异</div>
            </div>
          )}
        </div>
      </section>
    </div>
  )
}
