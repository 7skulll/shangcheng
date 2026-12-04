import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { AlertOctagon, CheckCircle2, RefreshCw, RotateCw, ShieldAlert, Terminal } from 'lucide-react'
import { opsAdminApi } from '../../shared/api/endpoints'
import { toast } from '../../shared/store/toastStore'
import { formatDateTime } from '../../shared/utils/format'

function methodBadgeClass(method: string) {
  switch (method.toUpperCase()) {
    case 'GET':
      return 'bg-sky-50 text-sky-700 border-sky-200/80'
    case 'POST':
      return 'bg-emerald-50 text-emerald-700 border-emerald-200/80'
    case 'PUT':
    case 'PATCH':
      return 'bg-amber-50 text-amber-700 border-amber-200/80'
    case 'DELETE':
      return 'bg-rose-50 text-rose-700 border-rose-200/80'
    default:
      return 'bg-slate-100 text-slate-700 border-slate-200'
  }
}

export function AdminOpsPage() {
  const queryClient = useQueryClient()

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
      toast.success(`死信记录 #${id} 已触发重放`)
    },
    onError: (err) => toast.error(err instanceof Error ? err.message : '重放失败'),
  })

  const dlqList = dlqQuery.data ?? []
  const auditItems = auditQuery.data?.items ?? []
  const isOkOutcome = (outcome: string) => outcome === 'SUCCESS' || outcome === 'ALLOWED'
  const deniedCount = auditItems.filter((a) => !isOkOutcome(a.outcome)).length

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-slate-900">死信队列与安全审计</h1>
          <p className="text-sm text-slate-500 mt-1">
            监控异步消费异常事件并支持一键重放，追踪管理端敏感操作审计日志
          </p>
        </div>
        <button
          type="button"
          onClick={() => {
            dlqQuery.refetch()
            auditQuery.refetch()
          }}
          className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200 bg-white px-3.5 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50 cursor-pointer"
        >
          <RefreshCw
            className={`w-3.5 h-3.5 ${dlqQuery.isFetching || auditQuery.isFetching ? 'animate-spin' : ''}`}
          />
          刷新
        </button>
      </div>

      {/* Ops Summary Strip */}
      <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
        <div className="rounded-2xl border border-slate-200/80 bg-white p-5 shadow-2xs flex items-center justify-between">
          <div>
            <div className="text-xs font-medium text-slate-500">死信记录数</div>
            <div
              className={`text-2xl font-bold mt-1.5 tabular-nums ${
                dlqList.length > 0 ? 'text-rose-600' : 'text-emerald-700'
              }`}
            >
              {dlqList.length}
            </div>
          </div>
          <div className="w-10 h-10 rounded-xl bg-rose-50 text-rose-600 flex items-center justify-center">
            <AlertOctagon className="w-5 h-5" />
          </div>
        </div>

        <div className="rounded-2xl border border-slate-200/80 bg-white p-5 shadow-2xs flex items-center justify-between">
          <div>
            <div className="text-xs font-medium text-slate-500">审计日志总量</div>
            <div className="text-2xl font-bold text-slate-900 mt-1.5 tabular-nums">
              {auditQuery.data?.total ?? 0}
            </div>
          </div>
          <div className="w-10 h-10 rounded-xl bg-indigo-50 text-indigo-600 flex items-center justify-center">
            <Terminal className="w-5 h-5" />
          </div>
        </div>

        <div className="rounded-2xl border border-slate-200/80 bg-white p-5 shadow-2xs flex items-center justify-between">
          <div>
            <div className="text-xs font-medium text-slate-500">近期拦截 / 异常请求</div>
            <div className="text-2xl font-bold text-amber-700 mt-1.5 tabular-nums">
              {deniedCount}
            </div>
          </div>
          <div className="w-10 h-10 rounded-xl bg-amber-50 text-amber-600 flex items-center justify-center">
            <ShieldAlert className="w-5 h-5" />
          </div>
        </div>
      </div>

      {/* Dead Letters */}
      <section className="rounded-2xl border border-slate-200/80 bg-white overflow-hidden shadow-2xs">
        <div className="px-5 py-4 border-b border-slate-200/80 flex items-center justify-between">
          <h2 className="font-semibold text-sm text-slate-900">
            异步消费死信队列 ({dlqList.length})
          </h2>
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-sm text-left">
            <thead className="bg-slate-50/80 text-slate-500 text-xs">
              <tr>
                <th className="px-5 py-3 font-semibold">ID / 事件</th>
                <th className="px-5 py-3 font-semibold">消费组 / Topic</th>
                <th className="px-5 py-3 font-semibold">状态 / 失败原因</th>
                <th className="px-5 py-3 font-semibold text-right">操作</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {dlqList.map((item) => (
                <tr key={item.id} className="hover:bg-slate-50/70 transition">
                  <td className="px-5 py-3 text-xs">
                    <div className="font-mono font-semibold text-slate-900">
                      #{item.id} · {item.eventType}
                    </div>
                    <div className="text-slate-400 font-mono mt-0.5">{item.eventId}</div>
                  </td>
                  <td className="px-5 py-3 text-xs text-slate-600">
                    <div className="font-medium text-slate-800">{item.consumerGroup}</div>
                    <div className="text-slate-400 font-mono mt-0.5">{item.topic}</div>
                  </td>
                  <td className="px-5 py-3 text-xs">
                    <div className="font-medium text-slate-800 tabular-nums">
                      {item.status}（重放 {item.replayCount} 次）
                    </div>
                    <div className="text-rose-600 truncate max-w-xs mt-0.5" title={item.lastError ?? ''}>
                      {item.lastError || '—'}
                    </div>
                  </td>
                  <td className="px-5 py-3 text-right">
                    <button
                      type="button"
                      disabled={replayMutation.isPending}
                      onClick={() => replayMutation.mutate(item.id)}
                      className="inline-flex items-center gap-1 rounded-xl bg-indigo-600 hover:bg-indigo-500 px-3 py-1.5 text-xs font-semibold text-white cursor-pointer"
                    >
                      <RotateCw className="w-3 h-3" />
                      重放
                    </button>
                  </td>
                </tr>
              ))}
              {dlqQuery.data && dlqList.length === 0 && (
                <tr>
                  <td colSpan={4} className="px-5 py-10 text-center">
                    <CheckCircle2 className="w-7 h-7 text-emerald-500 mx-auto mb-1.5" />
                    <div className="text-sm text-slate-500">当前无死信记录，异步消费健康</div>
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      </section>

      {/* Audit logs */}
      <section className="rounded-2xl border border-slate-200/80 bg-white overflow-hidden shadow-2xs">
        <div className="px-5 py-4 border-b border-slate-200/80 flex items-center justify-between">
          <h2 className="font-semibold text-sm text-slate-900">
            后台操作审计日志（展示最近 {auditItems.length} / 共 {auditQuery.data?.total ?? 0} 条）
          </h2>
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-sm text-left">
            <thead className="bg-slate-50/80 text-slate-500 text-xs">
              <tr>
                <th className="px-4 py-3 font-semibold">操作者</th>
                <th className="px-4 py-3 font-semibold">请求路径</th>
                <th className="px-4 py-3 font-semibold">结果 / 状态码</th>
                <th className="px-4 py-3 font-semibold text-right">耗时 / IP</th>
                <th className="px-4 py-3 font-semibold text-right">时间</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {auditItems.map((log) => (
                <tr key={log.id} className="hover:bg-slate-50/70 transition">
                  <td className="px-4 py-3 text-xs whitespace-nowrap">
                    <span className="font-medium text-slate-900">
                      {log.actorUsername ?? `user#${log.actorUserId ?? '—'}`}
                    </span>
                    <span className="ml-1.5 rounded bg-slate-100 px-1.5 py-0.5 text-[10px] font-medium text-slate-600">
                      {log.actorRole ?? '—'}
                    </span>
                  </td>
                  <td className="px-4 py-3 text-xs">
                    <div className="flex items-center gap-2 max-w-[220px] xl:max-w-xs">
                      <span
                        className={`rounded border px-1.5 py-0.5 font-mono text-[10px] font-semibold shrink-0 ${methodBadgeClass(log.httpMethod)}`}
                      >
                        {log.httpMethod}
                      </span>
                      <span
                        className="font-mono text-slate-700 truncate"
                        title={log.requestPath}
                      >
                        {log.requestPath}
                      </span>
                    </div>
                  </td>
                  <td className="px-4 py-3 text-xs whitespace-nowrap">
                    <span
                      className={`inline-flex items-center rounded-full border px-2 py-0.5 text-[11px] font-medium tabular-nums ${
                        isOkOutcome(log.outcome)
                          ? 'bg-emerald-50 text-emerald-700 border-emerald-200/80'
                          : 'bg-rose-50 text-rose-700 border-rose-200/80'
                      }`}
                    >
                      {log.outcome} · {log.httpStatus}
                    </span>
                  </td>
                  <td className="px-4 py-3 text-xs text-slate-500 text-right tabular-nums whitespace-nowrap">
                    {log.durationMs}ms · {log.clientIp ?? '—'}
                  </td>
                  <td className="px-4 py-3 text-xs text-slate-500 text-right tabular-nums whitespace-nowrap">
                    {formatDateTime(log.createdAt)}
                  </td>
                </tr>
              ))}
              {auditQuery.data && auditItems.length === 0 && (
                <tr>
                  <td colSpan={5} className="px-5 py-10 text-center text-slate-400 text-sm">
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
