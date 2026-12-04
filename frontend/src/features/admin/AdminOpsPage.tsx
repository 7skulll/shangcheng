import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { RefreshCw, RotateCw } from 'lucide-react'
import { opsAdminApi } from '../../shared/api/endpoints'
import { formatDateTime } from '../../shared/utils/format'

export function AdminOpsPage() {
  const queryClient = useQueryClient()
  const [notice, setNotice] = useState<{ type: 'ok' | 'err'; text: string } | null>(null)

  const dlqQuery = useQuery({
    queryKey: ['admin', 'dead-letters'],
    queryFn: () => opsAdminApi.listDeadLetters(),
  })

  const auditQuery = useQuery({
    queryKey: ['admin', 'audit-logs'],
    queryFn: () => opsAdminApi.listAuditLogs(50),
  })

  const replayMutation = useMutation({
    mutationFn: (id: number) => opsAdminApi.replayDeadLetter(id),
    onSuccess: (_res, id) => {
      queryClient.invalidateQueries({ queryKey: ['admin', 'dead-letters'] })
      setNotice({ type: 'ok', text: `死信记录 #${id} 已触发重放` })
    },
    onError: (err) => setNotice({ type: 'err', text: err instanceof Error ? err.message : '重放失败' }),
  })

  return (
    <div className="space-y-8">
      <div className="flex items-center justify-between">
        <h1 className="text-2xl font-bold text-slate-900">死信队列与后台审计日志</h1>
        <button
          type="button"
          onClick={() => {
            dlqQuery.refetch()
            auditQuery.refetch()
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

      {/* Dead Letters */}
      <section className="rounded-xl border border-slate-200 bg-white overflow-hidden">
        <div className="px-5 py-3 border-b border-slate-200 font-semibold text-sm text-slate-800">
          异步消费死信队列 ({dlqQuery.data?.length ?? 0})
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-sm text-left">
            <thead className="bg-slate-50 text-slate-500 text-xs uppercase">
              <tr>
                <th className="px-4 py-2.5">ID / 事件</th>
                <th className="px-4 py-2.5">消费组 / Topic</th>
                <th className="px-4 py-2.5">状态 / 失败原因</th>
                <th className="px-4 py-2.5">操作</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {(dlqQuery.data ?? []).map((item) => (
                <tr key={item.id}>
                  <td className="px-4 py-2.5 text-xs">
                    <div className="font-mono font-semibold">#{item.id} · {item.eventType}</div>
                    <div className="text-slate-400 font-mono">{item.eventId}</div>
                  </td>
                  <td className="px-4 py-2.5 text-xs text-slate-600">
                    <div>{item.consumerGroup}</div>
                    <div className="text-slate-400">{item.topic}</div>
                  </td>
                  <td className="px-4 py-2.5 text-xs">
                    <div className="font-medium">{item.status} (重放 {item.replayCount} 次)</div>
                    <div className="text-rose-600 truncate max-w-xs">{item.lastError || '—'}</div>
                  </td>
                  <td className="px-4 py-2.5">
                    <button
                      type="button"
                      disabled={replayMutation.isPending}
                      onClick={() => replayMutation.mutate(item.id)}
                      className="inline-flex items-center gap-1 rounded bg-indigo-600 hover:bg-indigo-500 px-2.5 py-1 text-xs font-semibold text-white cursor-pointer"
                    >
                      <RotateCw className="w-3 h-3" />
                      重放
                    </button>
                  </td>
                </tr>
              ))}
              {dlqQuery.data && dlqQuery.data.length === 0 && (
                <tr>
                  <td colSpan={4} className="px-4 py-6 text-center text-slate-400">
                    当前无死信记录
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      </section>

      {/* Audit logs */}
      <section className="rounded-xl border border-slate-200 bg-white overflow-hidden">
        <div className="px-5 py-3 border-b border-slate-200 font-semibold text-sm text-slate-800">
          后台操作审计日志（总计 {auditQuery.data?.total ?? 0} 条）
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-sm text-left">
            <thead className="bg-slate-50 text-slate-500 text-xs uppercase">
              <tr>
                <th className="px-4 py-2.5">操作者</th>
                <th className="px-4 py-2.5">请求</th>
                <th className="px-4 py-2.5">结果 / HTTP</th>
                <th className="px-4 py-2.5">耗时 / IP</th>
                <th className="px-4 py-2.5">时间</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {(auditQuery.data?.items ?? []).map((log) => (
                <tr key={log.id}>
                  <td className="px-4 py-2.5 text-xs">
                    {log.actorUsername ?? `user#${log.actorUserId ?? '—'}`} ({log.actorRole ?? '—'})
                  </td>
                  <td className="px-4 py-2.5 font-mono text-xs text-slate-700">
                    {log.httpMethod} {log.requestPath}
                  </td>
                  <td className="px-4 py-2.5 text-xs">
                    <span
                      className={`rounded px-1.5 py-0.5 font-medium ${
                        log.outcome === 'ALLOWED'
                          ? 'bg-emerald-50 text-emerald-700'
                          : 'bg-rose-50 text-rose-700'
                      }`}
                    >
                      {log.outcome} · {log.httpStatus}
                    </span>
                  </td>
                  <td className="px-4 py-2.5 text-xs text-slate-500">
                    {log.durationMs}ms · {log.clientIp ?? '—'}
                  </td>
                  <td className="px-4 py-2.5 text-xs text-slate-500">{formatDateTime(log.createdAt)}</td>
                </tr>
              ))}
              {auditQuery.data && auditQuery.data.items.length === 0 && (
                <tr>
                  <td colSpan={5} className="px-4 py-6 text-center text-slate-400">
                    暂无审计日志
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      </section>
    </div>
  )
}
