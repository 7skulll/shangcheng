import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Download, RefreshCw } from 'lucide-react'
import { reconciliationApi } from '../../shared/api/endpoints'
import { StatusBadge } from '../../shared/components/StatusBadge'
import { formatDateTime, formatFen } from '../../shared/utils/format'

export function AdminReconciliationPage() {
  const queryClient = useQueryClient()
  const todayUtc = new Date().toISOString().slice(0, 10)
  const [billDate, setBillDate] = useState(todayUtc)
  const [selectedBatchNo, setSelectedBatchNo] = useState<string | undefined>(undefined)
  const [notice, setNotice] = useState<{ type: 'ok' | 'err'; text: string } | null>(null)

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
      setNotice({
        type: 'ok',
        text: `已完成 ${batch.billDate} 对账（批次 ${batch.batchNo}）：渠道 ${batch.totalBillRecords} 条，本地 ${batch.totalLocalRecords} 条，匹配 ${batch.matchedCount} 条，差异 ${batch.discrepancyCount} 条。`,
      })
    },
    onError: (err) => setNotice({ type: 'err', text: err instanceof Error ? err.message : '拉取账单对账失败' }),
  })

  const resolveMutation = useMutation({
    mutationFn: ({ no, action }: { no: string; action: string }) =>
      reconciliationApi.resolveDiscrepancy(no, action, `管理台演示处置：${action}`),
    onSuccess: (_res, vars) => {
      queryClient.invalidateQueries({ queryKey: ['admin', 'reconciliation'] })
      setNotice({ type: 'ok', text: `差异单 ${vars.no} 已执行处置：${vars.action}` })
    },
    onError: (err) => setNotice({ type: 'err', text: err instanceof Error ? err.message : '差异处置失败' }),
  })

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-slate-900">账单对账与差异处置</h1>
          <p className="text-sm text-slate-500 mt-1">
            通过 <code>TestPaymentChannelBillReader</code> 自动拉取 <code>TEST_PAY</code> 演示账单并核对本地支付/退款流水
          </p>
        </div>
        <button
          type="button"
          onClick={() => {
            batchesQuery.refetch()
            discrepanciesQuery.refetch()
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

      {/* Auto fetch bar */}
      <div className="rounded-xl border border-slate-200 bg-white p-5 flex flex-wrap items-center gap-3">
        <span className="text-sm font-medium text-slate-700">对账日期（UTC）：</span>
        <input
          type="date"
          value={billDate}
          onChange={(e) => setBillDate(e.target.value)}
          className="rounded-lg border border-slate-200 px-3 py-1.5 text-sm"
        />
        <button
          type="button"
          disabled={fetchMutation.isPending}
          onClick={() => fetchMutation.mutate()}
          className="inline-flex items-center gap-1.5 rounded-lg bg-indigo-600 hover:bg-indigo-500 disabled:opacity-50 px-4 py-2 text-sm font-semibold text-white cursor-pointer"
        >
          <Download className="w-4 h-4" />
          一键拉取 TEST_PAY 账单并对账
        </button>
      </div>

      {/* Batches */}
      <div className="rounded-xl border border-slate-200 bg-white overflow-hidden">
        <div className="px-5 py-3 border-b border-slate-200 font-semibold text-sm text-slate-800">
          对账批次列表
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-sm text-left">
            <thead className="bg-slate-50 text-slate-500 text-xs uppercase">
              <tr>
                <th className="px-4 py-2.5">批次号</th>
                <th className="px-4 py-2.5">日期 / 渠道</th>
                <th className="px-4 py-2.5">渠道 / 本地 / 匹配</th>
                <th className="px-4 py-2.5">差异数</th>
                <th className="px-4 py-2.5">完成时间</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {(batchesQuery.data ?? []).map((b) => (
                <tr
                  key={b.batchNo}
                  onClick={() => setSelectedBatchNo(b.batchNo)}
                  className={`cursor-pointer hover:bg-slate-50 ${
                    selectedBatchNo === b.batchNo ? 'bg-indigo-50/50' : ''
                  }`}
                >
                  <td className="px-4 py-2.5 font-mono text-xs">{b.batchNo}</td>
                  <td className="px-4 py-2.5 text-xs">
                    {b.billDate} · {b.channel}
                  </td>
                  <td className="px-4 py-2.5 text-xs">
                    {b.totalBillRecords} / {b.totalLocalRecords} /{' '}
                    <strong className="text-emerald-700">{b.matchedCount}</strong>
                  </td>
                  <td className="px-4 py-2.5">
                    <span className={b.discrepancyCount > 0 ? 'font-bold text-rose-600' : 'text-slate-500'}>
                      {b.discrepancyCount}
                    </span>
                  </td>
                  <td className="px-4 py-2.5 text-xs text-slate-500">{formatDateTime(b.completedAt)}</td>
                </tr>
              ))}
              {batchesQuery.data && batchesQuery.data.length === 0 && (
                <tr>
                  <td colSpan={5} className="px-4 py-6 text-center text-slate-400">
                    暂无对账批次，请点击上方按钮拉取演示账单
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      </div>

      {/* Discrepancies */}
      <div className="rounded-xl border border-slate-200 bg-white overflow-hidden">
        <div className="px-5 py-3 border-b border-slate-200 flex items-center justify-between">
          <span className="font-semibold text-sm text-slate-800">
            差异清单 {selectedBatchNo ? `（批次 ${selectedBatchNo}）` : '（全部）'}
          </span>
          {selectedBatchNo && (
            <button
              type="button"
              onClick={() => setSelectedBatchNo(undefined)}
              className="text-xs text-indigo-600 hover:underline cursor-pointer"
            >
              查看全部差异
            </button>
          )}
        </div>
        <div className="divide-y divide-slate-100">
          {(discrepanciesQuery.data ?? []).map((d) => (
            <div key={d.discrepancyNo} className="p-4 flex flex-wrap items-center justify-between gap-3 text-sm">
              <div className="space-y-1">
                <div className="flex items-center gap-2">
                  <span className="font-mono text-xs font-semibold">{d.discrepancyNo}</span>
                  <span className="rounded bg-rose-50 text-rose-700 px-2 py-0.5 text-xs font-medium">
                    {d.discrepancyType}
                  </span>
                  <StatusBadge status={d.status} />
                </div>
                <div className="text-xs text-slate-500">
                  订单 {d.orderNo ?? '—'} · 渠道金额 {formatFen(d.channelAmount, d.currency)} / 本地金额{' '}
                  {formatFen(d.localAmount, d.currency)} · 渠道状态 {d.channelStatus ?? '—'} / 本地状态{' '}
                  {d.localStatus ?? '—'}
                </div>
              </div>

              {d.status === 'OPEN' && (
                <div className="flex flex-wrap gap-1.5">
                  {d.discrepancyType === 'STATUS_LAG' && d.bizType === 'PAYMENT' && (
                    <button
                      type="button"
                      disabled={resolveMutation.isPending}
                      onClick={() => resolveMutation.mutate({ no: d.discrepancyNo, action: 'COMPENSATE_PAYMENT' })}
                      className="rounded bg-emerald-600 hover:bg-emerald-500 px-2.5 py-1 text-xs font-semibold text-white cursor-pointer"
                    >
                      补单确认支付
                    </button>
                  )}
                  {d.discrepancyType === 'STATUS_LAG' && d.bizType === 'REFUND' && (
                    <button
                      type="button"
                      disabled={resolveMutation.isPending}
                      onClick={() => resolveMutation.mutate({ no: d.discrepancyNo, action: 'COMPENSATE_REFUND' })}
                      className="rounded bg-purple-600 hover:bg-purple-500 px-2.5 py-1 text-xs font-semibold text-white cursor-pointer"
                    >
                      补单确认退款
                    </button>
                  )}
                  <button
                    type="button"
                    disabled={resolveMutation.isPending}
                    onClick={() => resolveMutation.mutate({ no: d.discrepancyNo, action: 'MANUAL_RESOLVE' })}
                    className="rounded border border-slate-200 hover:bg-slate-50 px-2.5 py-1 text-xs text-slate-700 cursor-pointer"
                  >
                    人工已处理
                  </button>
                  <button
                    type="button"
                    disabled={resolveMutation.isPending}
                    onClick={() => resolveMutation.mutate({ no: d.discrepancyNo, action: 'MARK_IGNORED' })}
                    className="rounded border border-slate-200 hover:bg-slate-50 px-2.5 py-1 text-xs text-slate-500 cursor-pointer"
                  >
                    忽略
                  </button>
                </div>
              )}
            </div>
          ))}
          {discrepanciesQuery.data && discrepanciesQuery.data.length === 0 && (
            <div className="p-6 text-center text-sm text-slate-400">暂无对账差异 🎉</div>
          )}
        </div>
      </div>
    </div>
  )
}
